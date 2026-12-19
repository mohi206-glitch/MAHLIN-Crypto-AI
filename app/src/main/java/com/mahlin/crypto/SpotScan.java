package com.mahlin.crypto;

import java.util.*;

final class SpotScan {
    static List<String> universe()throws Exception{
        Market.Snapshot snap=Market.toobit();
        Map<String,Double> movement=new HashMap<>();
        for(Market.Quote q:snap.rows)movement.put(q.symbol,Math.abs(q.change));
        List<String> all=new ArrayList<>(Market.activeCatalog().keySet());
        all.sort(Comparator.<String>comparingDouble(x->-movement.getOrDefault(x,-1d)).thenComparing(x->x));
        return all;
    }
    static final Map<String,Indicators.Candle> weeks=new java.util.concurrent.ConcurrentHashMap<>();
    static Indicators.Candle week(String s)throws Exception{
        Indicators.Candle w=weeks.get(s);
        if(w==null||Market.now()-w.time>=PaperSignal.period("1w")){
            List<Indicators.Candle> bars=Market.closed(s,"1w",3);
            w=bars.get(bars.size()-1);weeks.put(s,w);
        }
        return w;
    }
    static int leverage(PaperSignal.Plan p,int choice){
        if(PaperSignal.SPOT.equals(p.market))return 1;
        if(choice!=0)return choice;
        return Math.max(1,Math.min(5,(int)(.07*p.entry/(1.6*p.atr))));
    }
    static PaperSignal.Plan analyze(String s,String market,int choice)throws Exception{
        Indicators.Candle w=week(s);
        Indicators.Result h=Market.technical(s,"1h");
        PaperSignal.Plan p=PaperSignal.evaluate(s,market,"1h",h);
        p.redWeek=w.close<w.open;
        p.rank=p.score*10+(p.redWeek?8:0);
        p.confirmation=(p.redWeek?"هفته بسته قرمز":"هفته بسته غیرقرمز")+String.format(Locale.US," • 1h %+.2f%%",h.change);
        if(!p.redWeek&&!p.eligible())return p;
        Indicators.Result f=Market.technical(s,"4h"),d=Market.technical(s,"1d"),m=Market.technical(s,"15m");
        p.aligned=PaperSignal.confirmed(p,f,Market.now());
        p.confirmation+=String.format(Locale.US," • 4h %+.2f%% • 1d %+.2f%% • 15m %+.2f%%",f.change,d.change,m.change);
        if(!p.eligible())return p;
        int dir=p.direction();
        if(dir*(m.close-m.ema20)<0||dir*(d.close-d.ema20)<0&&!p.aligned){
            p.side="WAIT";p.reason="تأیید چندبازه‌ای کافی نیست";return p;
        }
        if(!PaperMarket.exists(s,market)){p.side="WAIT";p.reason="قرارداد فعال ندارد";return p;}
        PaperMarket.checkBook(s);
        p.leverage=leverage(p,choice);
        if(PaperSignal.FUTURES.equals(market)&&p.leverage>PaperMarket.leverageLimit(s)){
            p.side="WAIT";p.reason="اهرم خارج از محدوده قرارداد";return p;
        }
        p.rank+=30+(p.aligned?10:0)+(h.volumeRatio>1.5?6:0);
        return p;
    }
}
