package com.mahlin.crypto;

import java.util.*;

final class PaperLedger {
    static final double INITIAL=10000, FEE=.001, SLIP=.0005;
    static class Position {
        String id,symbol,market,side,signalId,source;
        long opened,closed,lastTime;
        int leverage;
        double entry,stop,target,margin,qty,openFee,exit,exitFee,pnl,lastPrice;
        String reason;
        int direction(){return "SHORT".equals(side)?-1:1;}
        String key(){return market+":"+symbol;}
        double unrealized(double price){return direction()*(price-entry)*qty;}
        double liquidationReference(){return direction()==1?Math.max(0,(entry-margin/qty)/((1-FEE)*(1-SLIP))):(entry+margin/qty)/((1+FEE)*(1+SLIP));}
    }
    static class Account {
        double cash=INITIAL;
        ArrayList<Position> open=new ArrayList<>(),history=new ArrayList<>();
        LinkedHashSet<String> used=new LinkedHashSet<>();
        long serial,lastCycle,lastScan;
        String lastStatus="هنوز بررسی نشده";
        boolean auto;
        String autoMarket=PaperSignal.SPOT;
        double autoMargin=100;
        long autoUntil;
        int scanOffset;
        double realized(){double x=cash-INITIAL;for(Position p:open)x+=p.margin+p.openFee;return x;}
        double equity(){double x=cash;for(Position p:open)x+=Math.max(0,p.margin+p.unrealized(p.lastPrice)-p.lastPrice*p.qty*FEE);return x;}
    }
    static boolean finite(double x){return Double.isFinite(x);}
    static Position open(Account a,PaperSignal.Plan p,PaperMarket.Price q,double margin,String source,long now){
        if(p==null||q==null||!p.eligible()||!p.fresh(now)||!q.fresh(now)||!p.inZone(q.price)||!q.symbol.equals(p.symbol)||!q.market.equals(p.market))throw new IllegalArgumentException("قیمت یا سناریو معتبر نیست یا خارج از محدوده ورود است");
        if(!(PaperSignal.SPOT.equals(p.market)||PaperSignal.FUTURES.equals(p.market))||p.leverage<1||p.leverage>3||(PaperSignal.SPOT.equals(p.market)&&(!"LONG".equals(p.side)||p.leverage!=1)))throw new IllegalArgumentException("نوع پوزیشن نامعتبر");
        if(a.open.size()>=5)throw new IllegalArgumentException("حداکثر ۵ پوزیشن باز");
        if(a.used.contains(p.id()))throw new IllegalArgumentException("این سیگنال قبلاً استفاده شده");
        for(Position o:a.open)if(o.key().equals(q.key()))throw new IllegalArgumentException("برای این بازار پوزیشن باز وجود دارد");
        if(!finite(margin)||margin<10||margin>1000||margin>a.cash*.25)throw new IllegalArgumentException("مارجین باید ۱۰ تا ۱۰۰۰ تتر و حداکثر ۲۵٪ موجودی آزاد باشد");
        double fill=q.price*(1+p.direction()*SLIP),notional=margin*p.leverage,qty=notional/fill,fee=notional*FEE;
        if(!finite(fill)||!finite(qty)||qty<=0||fee+margin>a.cash||p.direction()*(fill-p.stop)<=0||p.direction()*(p.target-fill)<=0)throw new IllegalArgumentException("سطوح ورود یا موجودی نامعتبر است");
        double risk=Math.abs(fill-p.stop)*qty+fee+p.stop*qty*FEE;
        if(risk>Math.min(a.equity()*.02,margin*.30))throw new IllegalArgumentException("ریسک آزمایشی بیش از سقف مدل است");
        Position pos=new Position();pos.id="P"+(++a.serial);pos.symbol=p.symbol;pos.market=p.market;pos.side=p.side;pos.signalId=p.id();pos.source=source;
        pos.leverage=p.leverage;pos.margin=margin;pos.qty=qty;pos.entry=fill;pos.stop=p.stop;pos.target=p.target;pos.openFee=fee;pos.opened=now;pos.lastTime=q.time;pos.lastPrice=q.price;
        a.cash-=margin+fee;a.open.add(pos);a.used.add(p.id());while(a.used.size()>1000)a.used.remove(a.used.iterator().next());
        return pos;
    }
    static Position close(Account a,String id,PaperMarket.Price q,String reason,long now){
        Position pos=null;for(Position p:a.open)if(p.id.equals(id)){pos=p;break;}
        if(pos==null)throw new IllegalArgumentException("پوزیشن یافت نشد");
        if(q==null||!q.key().equals(pos.key())||!q.fresh(now)||q.time<pos.lastTime)throw new IllegalArgumentException("قیمت تازه برای بستن موجود نیست");
        double fill=q.price*(1-pos.direction()*SLIP),fees=fill*pos.qty*FEE,profit=pos.unrealized(fill);
        double recovered=Math.max(0,pos.margin+profit-fees);
        double actualFees=Math.min(fees,Math.max(0,pos.margin+profit));
        pos.exit=fill;pos.exitFee=actualFees;pos.pnl=recovered-pos.margin-pos.openFee;pos.closed=now;pos.lastPrice=q.price;pos.lastTime=q.time;
        pos.reason=recovered<=0?"اتمام مارجین دمو":reason;
        a.cash+=recovered;a.open.remove(pos);a.history.add(0,pos);while(a.history.size()>200)a.history.remove(a.history.size()-1);
        return pos;
    }
    static int mark(Account a,PaperMarket.Price quote,long now){
        if(quote==null||!quote.fresh(now))return 0;
        ArrayList<Position> found=new ArrayList<>(a.open);int closed=0;
        for(Position p:found){
            if(!p.key().equals(quote.key())||quote.time<p.lastTime)continue;
            p.lastPrice=quote.price;p.lastTime=quote.time;
            double fill=quote.price*(1-p.direction()*SLIP);
            String reason=null;
            if(PaperSignal.FUTURES.equals(p.market)&&p.margin+p.unrealized(fill)-fill*p.qty*FEE<=0)reason="اتمام مارجین دمو";
            else if(p.direction()*(quote.price-p.stop)<=0)reason="حد ضرر";
            else if(p.direction()*(quote.price-p.target)>=0)reason="حد سود";
            if(reason!=null){close(a,p.id,quote,reason,now);closed++;}
        }
        return closed;
    }
}
