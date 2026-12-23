package com.mahlin.crypto;

import java.util.*;

final class PaperLedger {
    static final double INITIAL=200, FEE=.001, SLIP=.0005, MAX_PORTFOLIO_RISK=.03, DAILY_RISK=.02;
    static final long DAY=86400000L;
    static class Position {
        String id,symbol,market,side,signalId,source,entryReason,frame;
        long opened,closed,lastTime;
        int leverage;
        double entry,stop,target,margin,qty,openFee,exit,exitFee,pnl,lastPrice;
        double funding,banked;
        boolean technicalTarget;
        long fundingThrough; // legacy watermark
        TreeSet<Long> appliedFunding=new TreeSet<>();
        TreeMap<Long,Double> observedMarks=new TreeMap<>();
        boolean quoteFailed,fundingEstimated,fundingUnavailable;
        double gapRisk(){return Math.max(0,-netAt(Math.max(entry*.01,stop-direction()*Math.abs(entry-initialStop))));}
        double targetPrice(){return target;}
        void migrateTarget(){
            if(technicalTarget)return;
            double distance=Math.abs(entry-(initialStop>0?initialStop:stop));
            target=Math.max(entry*.01,entry+direction()*2.2*Math.max(distance,entry*.001));
            technicalTarget=true;
        }
        void settle(PaperMarket.Price q){
            fundingUnavailable=q.fundingUnavailable;if(q.fundingUnavailable)fundingEstimated=true;
            for(Map.Entry<Long,Double> e:q.settlements.entrySet()){
                long t=e.getKey();
                if(t<=Math.max(opened,fundingThrough)||t>q.time||appliedFunding.contains(t))continue;
                Double px=q.settlementPrices.get(t);
                if(px==null||!finite(px)||px<=0){
                    var earlier=observedMarks.floorEntry(t);
                    px=earlier!=null?earlier.getValue():entry/(1+direction()*SLIP);
                    fundingEstimated=true;
                }
                if(finite(e.getValue())&&Math.abs(e.getValue())<=.1){
                    funding+=direction()*qty*px*e.getValue();appliedFunding.add(t);
                }
            }
            if(PaperSignal.FUTURES.equals(market))observedMarks.put(q.time,q.price);
            while(observedMarks.size()>1440)observedMarks.pollFirstEntry();
            target=targetPrice();
        }
        double initialStop,firstTarget,trailDistance,riskAtEntry;
        boolean managed,firstTaken,partial;
        String reason;
        int direction(){return "SHORT".equals(side)?-1:1;}
        String key(){return market+":"+symbol;}
        double unrealized(double price){return direction()*(price-entry)*qty;}
        double liquidationReference(){return direction()==1?Math.max(0,(entry-(margin-funding)/qty)/((1-FEE)*(1-SLIP))):(entry+(margin-funding)/qty)/((1+FEE)*(1+SLIP));}
        double exitFill(double price){return price*(1-direction()*SLIP);}
        double netAt(double price){double fill=exitFill(price);return Math.max(0,margin-funding+unrealized(fill)-fill*qty*FEE)-margin-openFee;}
        double risk(){return Math.max(0,-netAt(stop));}
        double breakEven(){return direction()==1?(entry+(openFee+funding)/qty)/((1-SLIP)*(1-FEE)):(entry-(openFee+funding)/qty)/((1+SLIP)*(1+FEE));}
    }
    static class Account {
        double cash=INITIAL,starting=INITIAL,spotCash=INITIAL/2;
        double spotDayStart=INITIAL/2,futuresDayStart=INITIAL/2,spotDayLoss,futuresDayLoss;
        int spotLossStreak,futuresLossStreak;
        boolean emergency;
        double free(String market){return PaperSignal.SPOT.equals(market)?spotCash:cash-spotCash;}
        double walletEquity(String market){double x=free(market);for(Position p:open)if(market.equals(p.market))x+=Math.max(0,p.margin+p.openFee+p.netAt(p.lastPrice));return x;}
        double walletRisk(String market){return open.stream().filter(p->market.equals(p.market)).mapToDouble(Position::risk).sum();}
        double walletDayLoss(String market){return PaperSignal.SPOT.equals(market)?spotDayLoss:futuresDayLoss;}
        double walletLimit(String market){return DAILY_RISK*(PaperSignal.SPOT.equals(market)?spotDayStart:futuresDayStart);}
        int streak(String market){return PaperSignal.SPOT.equals(market)?spotLossStreak:futuresLossStreak;}
        void cashChange(String market,double delta){cash+=delta;if(PaperSignal.SPOT.equals(market))spotCash+=delta;}
        void recordLoss(Position out){if(out.pnl<0){dayLoss-=out.pnl;if(PaperSignal.SPOT.equals(out.market))spotDayLoss-=out.pnl;else futuresDayLoss-=out.pnl;}
            if(!out.partial){boolean loss=out.pnl+out.banked<0;if(PaperSignal.SPOT.equals(out.market))spotLossStreak=loss?spotLossStreak+1:0;else futuresLossStreak=loss?futuresLossStreak+1:0;}}
        void migrateWallets(){double locked=open.stream().filter(p->PaperSignal.SPOT.equals(p.market)).mapToDouble(p->Math.max(0,p.margin+p.openFee+p.netAt(p.lastPrice))).sum();
            spotCash=Math.max(0,Math.min(cash,equity()/2-locked));}
         int autoLeverage=1;
        ArrayList<Position> open=new ArrayList<>(),history=new ArrayList<>();
        LinkedHashSet<String> used=new LinkedHashSet<>();
        long serial,lastCycle,lastScan;
        String lastStatus="هنوز بررسی نشده";
        boolean auto,autoManaged,autoConfirm;
        String autoMarket=PaperSignal.SPOT;
        double autoMargin=10,autoRiskPercent=.5;
        long autoUntil;
        int scanOffset,riskRulesVersion;
        long lossDay=-1;
        double dayStart=INITIAL,dayLoss;
        String autoPause="";
        double realized(){double x=cash-starting;for(Position p:open)x+=p.margin+p.openFee;return x;}
        double equity(){double x=cash;for(Position p:open)x+=Math.max(0,p.margin+p.openFee+p.netAt(p.lastPrice));return x;}
        double openRisk(){double r=0;for(Position p:open)r+=p.risk();return r;}
    }
    static boolean finite(double x){return Double.isFinite(x);}
    static void rollDay(Account a,long now){
        long day=Math.floorDiv(now,DAY);
        if(a.lossDay==day)return;
        a.lossDay=day;a.dayStart=Math.max(0,a.equity());a.dayLoss=0;
        a.spotDayStart=Math.max(0,a.walletEquity(PaperSignal.SPOT));a.futuresDayStart=Math.max(0,a.walletEquity(PaperSignal.FUTURES));
        a.spotDayLoss=a.futuresDayLoss=0;a.spotLossStreak=a.futuresLossStreak=0;
        // On migration, include available earlier exits from the current UTC day.
        for(int i=a.history.size()-1;i>=0;i--){Position p=a.history.get(i);if(Math.floorDiv(p.closed,DAY)==day)a.recordLoss(p);}
    }
    static double dailyLimit(Account a){return a.dayStart*DAILY_RISK;}
    static String autoBlock(Account a,long now){
        rollDay(a,now);
        if(a.emergency)return "توقف اضطراری فعال است";
        for(Position p:a.open)if(p.quoteFailed||p.fundingUnavailable||now-p.lastTime>120000L||p.lastTime>now+2000L)return "توقف ورود: قیمت یکی از پوزیشن‌های باز کهنه است";
        if(a.equity()<=a.starting*.80)return "توقف ورود: ارزش حساب به کف حفاظتی رسیده";
        if(a.dayLoss>=dailyLimit(a))return "توقف ورود: سقف زیان بسته‌شده روزانه UTC";
        if(a.openRisk()>=a.equity()*MAX_PORTFOLIO_RISK)return "توقف ورود: سقف ریسک کل پوزیشن‌ها";
        if(a.dayLoss+a.openRisk()>=dailyLimit(a))return "توقف ورود: بودجه ریسک روزانه پر است";
        return "";
    }
    static String marketBlock(Account a,String market,long now){
        String global=autoBlock(a,now);if(!global.isEmpty())return global;
        if(a.streak(market)>=3)return "سه زیان پیاپی؛ توقف ورود تا روز بعد UTC";
        if(a.walletEquity(market)<=0)return "موجودی کیف پول کافی نیست";
        if(a.walletDayLoss(market)+a.walletRisk(market)>=a.walletLimit(market))return "بودجه ریسک روزانه این کیف پول پر است";
        return "";
    }
    static double riskPerMargin(PaperSignal.Plan p,PaperMarket.Price q){
        if(p==null||q==null||!p.eligible()||!p.inZone(q.price)||!q.key().equals(p.market+":"+p.symbol))throw new IllegalArgumentException("قیمت یا سناریو برای محاسبه حجم معتبر نیست");
        double entry=q.price*(1+p.direction()*SLIP),exit=p.stop*(1-p.direction()*SLIP),qty=p.leverage/entry;
        if(p.direction()*(entry-p.stop)<=0||p.direction()*(p.target-entry)<=0)throw new IllegalArgumentException("سطوح ورود نامعتبر");
        double risk=(p.direction()*(entry-exit)+entry*FEE+exit*FEE)*qty;
        if(!finite(risk)||risk<=0)throw new IllegalArgumentException("ریسک قابل محاسبه نیست");
        // The modeled loss at a sampled stop cannot exceed isolated margin plus entry fee.
        return Math.min(risk,1+p.leverage*FEE);
    }
    static double netRewardRatio(PaperSignal.Plan p,PaperMarket.Price q){
        double entry=q.price*(1+p.direction()*SLIP),exit=p.target*(1-p.direction()*SLIP),qty=p.leverage/entry;
        double reward=(p.direction()*(exit-entry)-entry*FEE-exit*FEE)*qty;
        return reward/riskPerMargin(p,q);
    }
    static double sizedMargin(Account a,PaperSignal.Plan p,PaperMarket.Price q,double cap,double percent,boolean automatic,long now){
        if(!finite(cap)||cap<10||cap>1000||!finite(percent)||percent<0||percent>1)throw new IllegalArgumentException("سقف مارجین یا درصد ریسک نامعتبر");
        if(q==null||!q.fresh(now)||p==null||!p.fresh(now))throw new IllegalArgumentException("برای محاسبه حجم قیمت و سناریوی تازه لازم است");
        double per=riskPerMargin(p,q),equity=a.equity();
        if(netRewardRatio(p,q)<1)throw new IllegalArgumentException("هدف نهایی پس از کارمزد و لغزش کمتر از ریسک مدل است");
        if(per>.30)throw new IllegalArgumentException("فاصله حد ضرر یا اهرم بیش از محدوده مدل است");
        String reason=marketBlock(a,p.market,now);if(!reason.isEmpty())throw new IllegalArgumentException(reason);
        double wallet=a.walletEquity(p.market),free=a.free(p.market);
        double limit=Math.min(wallet*.02,equity*MAX_PORTFOLIO_RISK-a.openRisk());
        limit=Math.min(limit,dailyLimit(a)-a.dayLoss-a.openRisk());
        limit=Math.min(limit,a.walletLimit(p.market)-a.walletDayLoss(p.market)-a.walletRisk(p.market));
        double maximum=Math.min(cap,Math.min(free*.25,free/(1+p.leverage*FEE)));
        if(percent>0)maximum=Math.min(maximum,Math.min(limit,wallet*percent/100)/per);
        else if(per*cap>limit+1e-8||cap>maximum+1e-8)throw new IllegalArgumentException("مارجین ثابت بیش از بودجه ریسک یا موجودی آزاد است");
        double sized=percent==0?cap:Math.floor(maximum*100)/100;
        if(!finite(sized)||sized<10)throw new IllegalArgumentException("بودجه ریسک برای حداقل ۱۰ تتر مارجین کافی نیست");
        return sized;
    }
    static Position open(Account a,PaperSignal.Plan p,PaperMarket.Price q,double margin,String source,long now){
        return open(a,p,q,margin,0,source,true,now);
    }
    static Position open(Account a,PaperSignal.Plan p,PaperMarket.Price q,double maxMargin,double percent,String source,boolean managed,long now){
        if(p==null||q==null||!p.eligible()||!p.fresh(now)||!q.entryFresh(now)||q.fundingUnavailable||!p.inZone(q.price)||!q.symbol.equals(p.symbol)||!q.market.equals(p.market))throw new IllegalArgumentException("قیمت یا سناریو معتبر نیست یا خارج از محدوده ورود است");
        if(!(PaperSignal.SPOT.equals(p.market)||PaperSignal.FUTURES.equals(p.market))||p.leverage<1||p.leverage>5||p.leverage>q.maxLev||(PaperSignal.SPOT.equals(p.market)&&(!"LONG".equals(p.side)||p.leverage!=1)))throw new IllegalArgumentException("نوع پوزیشن نامعتبر");
        if(a.open.stream().filter(o->p.market.equals(o.market)).count()>=3)throw new IllegalArgumentException("حداکثر ۳ پوزیشن در هر بازار");
        if(a.open.size()>=5)throw new IllegalArgumentException("حداکثر ۵ پوزیشن باز");
        if(a.used.contains(p.id()))throw new IllegalArgumentException("این سیگنال قبلاً استفاده شده");
        for(Position o:a.open)if(o.key().equals(q.key()))throw new IllegalArgumentException("برای این بازار پوزیشن باز وجود دارد");
        rollDay(a,now);
        double margin=sizedMargin(a,p,q,maxMargin,percent,"AUTO".equals(source),now);
        double fill=q.price*(1+p.direction()*SLIP),notional=margin*p.leverage,qty=notional/fill,fee=notional*FEE;
        if(!finite(fill)||!finite(qty)||qty<=0||fee+margin>a.free(p.market)||p.direction()*(fill-p.stop)<=0||p.direction()*(p.target-fill)<=0)throw new IllegalArgumentException("سطوح ورود یا موجودی نامعتبر است");
        Position pos=new Position();pos.id="P"+(++a.serial);pos.symbol=p.symbol;pos.market=p.market;pos.side=p.side;pos.signalId=p.id();pos.source=source;
        pos.leverage=p.leverage;pos.margin=margin;pos.qty=qty;pos.entry=fill;pos.stop=p.stop;pos.initialStop=p.stop;pos.target=p.target;pos.openFee=fee;pos.opened=now;pos.lastTime=q.time;pos.lastPrice=q.price;
        pos.technicalTarget=true;
        if(!(pos.target>0&&finite(pos.target)))throw new IllegalArgumentException("هدف سود قابل دستیابی نیست");
        configure(pos);pos.managed=managed;pos.riskAtEntry=pos.risk();pos.frame=p.frame;pos.entryReason=p.reason+(p.confirmation==null||p.confirmation.isEmpty()?"":" | "+p.confirmation)+(p.candleEvidence==null||p.candleEvidence.isEmpty()?"":" | کندل: "+p.candleEvidence);
        pos.observedMarks.put(q.time,q.price);a.cashChange(p.market,-margin-fee);a.open.add(pos);a.used.add(p.id());while(a.used.size()>1000)a.used.remove(a.used.iterator().next());
        return pos;
    }
    static void configure(Position p){
        if(p.initialStop<=0)p.initialStop=p.stop;
        if(p.trailDistance<=0)p.trailDistance=Math.abs(p.entry-p.initialStop);
        if(p.firstTarget<=0){
            double distance=Math.min(p.trailDistance,.5*Math.abs(p.target-p.entry));
            p.firstTarget=p.entry+p.direction()*distance;
        }
    }
    static Position find(Account a,String id){for(Position p:a.open)if(p.id.equals(id))return p;throw new IllegalArgumentException("پوزیشن یافت نشد");}
    static void validateQuote(Position pos,PaperMarket.Price q,long now){
        if(q==null||!q.key().equals(pos.key())||!q.fresh(now)||q.time<pos.lastTime)throw new IllegalArgumentException("قیمت تازه برای مدیریت پوزیشن موجود نیست");
    }
    static boolean advanceStop(Position p,double candidate,double reference){
        if(!finite(candidate)||candidate<=0||p.direction()*(reference-candidate)<=0||p.direction()*(candidate-p.stop)<=0||p.direction()*(p.target-candidate)<=0)return false;
        p.stop=candidate;return true;
    }
    static boolean moveBreakEven(Account a,String id,PaperMarket.Price q,long now){
        Position p=find(a,id);validateQuote(p,q,now);p.settle(q);
        if(!advanceStop(p,p.breakEven(),q.price))throw new IllegalArgumentException("قیمت هنوز اجازه انتقال ایمن حد ضرر به سربه‌سر را نمی‌دهد یا حد ضرر بهتر است");
        p.lastPrice=q.price;p.lastTime=q.time;p.quoteFailed=false;return true;
    }
    static void setManaged(Account a,String id,boolean managed){Position p=find(a,id);configure(p);p.managed=managed;}
    static Position close(Account a,String id,PaperMarket.Price q,String reason,long now){return closeFraction(a,id,q,1,reason,now);}
    static Position closeFraction(Account a,String id,PaperMarket.Price q,double fraction,String reason,long now){
        Position pos=find(a,id);validateQuote(pos,q,now);pos.settle(q);
        if(!finite(fraction)||fraction<=0||fraction>1)throw new IllegalArgumentException("درصد خروج نامعتبر");
        rollDay(a,now);
        double fill=pos.exitFill(q.price);
        if(pos.margin-pos.funding+pos.unrealized(fill)-fill*pos.qty*FEE<=0)fraction=1;
        if(fraction<1&&(pos.margin*fraction<1||pos.margin*(1-fraction)<1))throw new IllegalArgumentException("حجم باقیمانده برای خروج پله‌ای کافی نیست");
        final boolean partial=fraction<1;
        Position out=partial?new Position():pos;
        if(partial){
            out.technicalTarget=pos.technicalTarget;out.id=pos.id;out.symbol=pos.symbol;out.market=pos.market;out.side=pos.side;out.signalId=pos.signalId;out.source=pos.source;out.opened=pos.opened;out.leverage=pos.leverage;
            out.entryReason=pos.entryReason;out.frame=pos.frame;out.riskAtEntry=pos.riskAtEntry*fraction;pos.riskAtEntry-=out.riskAtEntry;
            out.entry=pos.entry;out.stop=pos.stop;out.initialStop=pos.initialStop;out.target=pos.target;out.firstTarget=pos.firstTarget;out.trailDistance=pos.trailDistance;
            out.fundingEstimated=pos.fundingEstimated;out.funding=pos.funding*fraction;pos.funding-=out.funding;out.margin=pos.margin*fraction;out.qty=pos.qty*fraction;out.openFee=pos.openFee*fraction;out.partial=true;
            pos.margin-=out.margin;pos.qty-=out.qty;pos.openFee-=out.openFee;pos.lastTime=q.time;pos.lastPrice=q.price;
        }
        double fees=fill*out.qty*FEE,profit=out.unrealized(fill),recovered=Math.max(0,out.margin-out.funding+profit-fees);
        out.exit=fill;out.exitFee=Math.min(fees,Math.max(0,out.margin-out.funding+profit));out.pnl=recovered-out.margin-out.openFee;out.closed=now;out.lastPrice=q.price;out.lastTime=q.time;
        out.reason=recovered<=0?"اتمام مارجین دمو":reason;
        if(partial){pos.banked+=out.pnl;pos.target=pos.targetPrice();}
        a.cashChange(out.market,recovered);if(!partial)a.open.remove(pos);
        a.history.add(0,out);while(a.history.size()>200)a.history.remove(a.history.size()-1);
        a.recordLoss(out);
        return out;
    }
    static int mark(Account a,PaperMarket.Price quote,long now){
        if(quote==null||!quote.fresh(now))return 0;
        ArrayList<Position> found=new ArrayList<>(a.open);int exits=0;
        for(Position p:found){
            if(!p.key().equals(quote.key())||quote.time<p.lastTime)continue;
            p.quoteFailed=false;
            p.settle(quote);p.lastPrice=quote.price;p.lastTime=quote.time;
            double fill=p.exitFill(quote.price);
            String reason=null;
            if(PaperSignal.FUTURES.equals(p.market)&&p.margin-p.funding+p.unrealized(fill)-fill*p.qty*FEE<=0)reason="اتمام مارجین دمو";
            else if(p.direction()*(quote.price-p.stop)<=0)reason="حد ضرر";
            else if(p.direction()*(quote.price-p.target)>=0)reason="هدف نهایی";
            if(reason!=null){close(a,p.id,quote,reason,now);exits++;continue;}
            if(!p.managed)continue;
            configure(p);
            if(!p.firstTaken&&p.direction()*(quote.price-p.firstTarget)>=0){
                if(p.margin>=2){closeFraction(a,p.id,quote,.5,"هدف اول • خروج ۵۰٪",now);exits++;}
                p.firstTaken=true;advanceStop(p,p.breakEven(),quote.price);
            }
            if(p.firstTaken){
                double candidate=quote.price-p.direction()*p.trailDistance;
                // Keep the stop at least as protective as modeled break-even, when feasible.
                candidate=p.direction()==1?Math.max(candidate,p.breakEven()):Math.min(candidate,p.breakEven());
                advanceStop(p,candidate,quote.price);
            }
        }
        return exits;
    }
}
