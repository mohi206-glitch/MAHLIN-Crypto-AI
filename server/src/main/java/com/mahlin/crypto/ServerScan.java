package com.mahlin.crypto;

import java.util.*;

final class SpotScan {
    private static volatile Market.Snapshot last;
    static String instrument(String s,String market){
        return PaperSignal.FUTURES.equals(market)?PaperMarket.contract(s):s;
    }
    private static final Map<String,Indicators.Result> benchmarks=new HashMap<>();
    private static synchronized Indicators.Result benchmark(String market)throws Exception{
        Indicators.Result btc=benchmarks.get(market);
        if(btc==null||Market.now()-btc.time>=3600000L)btc=Market.technical(instrument("BTCUSDT",market),"1h");
        benchmarks.put(market,btc);
        return btc;
    }
    static String context(Indicators.Result h){
        int n=h.closes.length-1,lo=n-5,hi=n-5;
        for(int i=n-20;i<n-5;i++){
            if(h.closes[i]<h.closes[lo])lo=i;
            if(h.closes[i]>h.closes[hi])hi=i;
        }
        String info="";
        if(h.close<h.closes[lo]){
            if(h.rsi>h.rsiLine[lo])info+=" • واگرایی مثبت RSI";
            if(h.macd>h.macdLine[lo])info+=" • واگرایی مثبت MACD";
        }else if(h.close>h.closes[hi]){
            if(h.rsi<h.rsiLine[hi])info+=" • واگرایی منفی RSI";
            if(h.macd<h.macdLine[hi])info+=" • واگرایی منفی MACD";
        }
        Indicators.Candle k=h.candles[n];
        if(k.high>h.resistance)info+=h.close>h.resistance?" • شکست مقاومت":" • شکست ناموفق سقف";
        if(k.low<h.support)info+=h.breakDown?" • شکست حمایت":" • شکست ناموفق کف";
        if(h.volumeRatio>1.5)info+=" • جهش حجم";
        return info;
    }
    static List<String> universe()throws Exception{
        Market.Snapshot snap=Market.toobit();last=snap;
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
        String key=instrument(s,market);
        Indicators.Candle w=week(key);
        Indicators.Result h=Market.technical(key,"1h");
        PaperSignal.Plan p=PaperSignal.evaluate(s,market,"1h",h);
        p.redWeek=w.close<w.open;
        p.rank=Math.min(100,p.rank+(p.redWeek?3:0));
        p.confirmation=p.regime+" • "+(p.redWeek?"هفته بسته قرمز":"هفته بسته غیرقرمز")+String.format(Locale.US," • 1h %+.2f%%",h.change);
        Market.Snapshot snapshot=PaperSignal.SPOT.equals(market)?last:null;
        Market.Quote ticker=snapshot==null?null:snapshot.byBase.get(PaperMarket.base(s));
        if(ticker!=null)p.confirmation+=String.format(Locale.US," • 24h %+.2f%%",ticker.change);
        p.confirmation+=context(h);
        if(!p.redWeek&&!p.eligible()){
            List<Indicators.Candle> four=Market.closed(key,"4h",3);
            Indicators.Candle k=four.get(four.size()-1);
            p.confirmation+=String.format(Locale.US," • 4h %+.2f%%",100*(k.close/k.open-1));
            return p;
        }
        Indicators.Result f=Market.technical(key,"4h"),d=Market.technical(key,"1d"),m=Market.technical(key,"15m");
        p.aligned=PaperSignal.confirmed(p,f,Market.now());
        p.confirmation+=String.format(Locale.US," • 4h %+.2f%% • 1d %+.2f%% • 15m %+.2f%%",f.change,d.change,m.change);
        if(!p.eligible())return p;
        Indicators.Result b=benchmark(market);
        int dir=p.direction();
        boolean alignedBTC=dir*(b.close-b.ema20)>0;
        p.confirmation+=alignedBTC?" • BTC هم‌جهت":" • BTC مخالف";
        if(alignedBTC)p.rank+=5;
        if(!alignedBTC&&!p.aligned){p.side="WAIT";p.reason="مخالفت روند بیت‌کوین و ۴ساعته";return p;}
        if(dir*(m.close-m.ema20)<0||dir*(d.close-d.ema20)<0&&!p.aligned){
            p.side="WAIT";p.reason="تأیید چندبازه‌ای کافی نیست";return p;
        }
        if(!PaperMarket.exists(s,market)){p.side="WAIT";p.reason="قرارداد فعال ندارد";return p;}
        PaperMarket.checkBook(key);
        p.leverage=leverage(p,choice);
        if(PaperSignal.FUTURES.equals(market)&&p.leverage>PaperMarket.leverageLimit(s)){
            p.side="WAIT";p.reason="اهرم خارج از محدوده قرارداد";return p;
        }
        p.rank=Math.min(100,p.rank+(p.aligned?8:0)+(h.volumeRatio>1.5?4:0));
        return p;
    }
}
