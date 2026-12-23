package com.mahlin.crypto;

final class PaperSignal {
    static final String SPOT="SPOT", FUTURES="FUTURES";
    static class Plan {
        String symbol,market,frame,side,reason;
        long candleTime,expires;
        int score,leverage;
        double entry,low,high,stop,target,atr,firstTarget;
        boolean positionOverlay,redWeek,aligned; int rank;
        String confirmation="",candleEvidence="",regime="نامشخص";double adx;
        boolean eligible(){return ("LONG".equals(side)||"SHORT".equals(side))&&Double.isFinite(entry)&&Double.isFinite(stop)&&Double.isFinite(target)&&Double.isFinite(low)&&Double.isFinite(high)&&entry>0&&stop>0&&target>0&&low>0&&high>=low&&entry>=low&&entry<=high&&direction()*(entry-stop)>0&&direction()*(target-entry)>0&&leverage>=1&&leverage<=5;}
        boolean drawable(){return eligible()||(positionOverlay&&Double.isFinite(entry)&&Double.isFinite(stop)&&Double.isFinite(target)&&entry>0&&stop>0&&target>0);}
        int direction(){return "SHORT".equals(side)?-1:1;}
        String id(){return market+":"+symbol+":"+frame+":"+candleTime+":"+side;}
        boolean inZone(double p){return Double.isFinite(p)&&p>=low&&p<=high;}
        boolean fresh(long now){return candleTime>0&&now>=candleTime&&now<=expires;}
    }
    static boolean confirmed(Plan p,Indicators.Result higher,long now){
        if(p==null||!p.eligible()||higher==null||higher.time<=0||higher.time>now||now-higher.time>period("4h")+60000L)return false;
        return p.direction()*(higher.close-higher.ema20)>0&&p.direction()*(higher.ema20-higher.ema50)>0;
    }
    static long period(String frame){return "1w".equals(frame)?604800000L:"15m".equals(frame)?900000L:"4h".equals(frame)?14400000L:"1d".equals(frame)?86400000L:3600000L;}
    static Plan evaluate(String symbol,String market,String frame,Indicators.Result r){
        Plan p=new Plan();p.symbol=symbol;p.market=market;p.frame=frame;p.candleTime=r.time;p.expires=r.time+period(frame)+60000L;p.atr=r.atr;p.side="WAIT";p.leverage=1;CandlePatterns.Shape shape=CandlePatterns.detect(r.candles,r.candles==null?-1:r.candles.length-1);p.candleEvidence=shape.label+" • "+shape.context;
        if(!Double.isFinite(r.close)||r.close<=0||!Double.isFinite(r.atr)||r.atr<=0){p.reason="دامنه نوسان معتبر نیست";return p;}
        double vol=r.atr/r.close;
        if(vol<.001||vol>.08){p.reason="دامنه نوسان خارج از محدوده مدل";return p;}
        boolean trendUp=r.close>r.ema20&&r.ema20>r.ema50,trendDown=r.close<r.ema20&&r.ema20<r.ema50;
        boolean longRsi=r.rsi>=45&&r.rsi<=68,shortRsi=r.rsi>=32&&r.rsi<=55;
        boolean longMacd=r.macd>r.signal,shortMacd=r.macd<r.signal;
        boolean activity=Double.isFinite(r.volumeRatio)&&r.volumeRatio>=.65;
        int longs=(trendUp?1:0)+(longRsi?1:0)+(longMacd?1:0)+(activity?1:0);
        int shorts=(trendDown?1:0)+(shortRsi?1:0)+(shortMacd?1:0)+(activity?1:0);
        p.score=FUTURES.equals(market)?Math.max(longs,shorts):longs;
        double adx=ExtraIndicators.calculate(r).adx;p.adx=Double.isFinite(adx)?adx:0;
        p.regime=vol>.035?"نوسان شدید":p.adx<20?"رنج":trendUp?"روند صعودی":trendDown?"روند نزولی":"گذار";
        p.rank=Math.min(100,p.score*15+(int)Math.min(25,p.adx/2)+(r.volumeRatio>=1?10:0));
        if(p.adx<20||vol>.035){p.reason="انتظار؛ روند ضعیف یا نوسان شدید";return p;}
        boolean longOk=longs==4&&!r.breakDown&&r.risk<=2;
        boolean shortOk=FUTURES.equals(market)&&shorts==4&&r.risk>=3;
        if(!longOk&&!shortOk){p.reason="انتظار؛ هم‌جهتی روند، RSI، MACD و حجم کامل نیست";return p;}
        int sign=longOk?1:-1;double distance=1.6*r.atr;
        p.side=longOk?"LONG":"SHORT";p.entry=r.close;
        double zone=Math.min(.35*r.atr,.004*r.close);
        p.low=r.close-zone;p.high=r.close+zone;p.stop=r.close-sign*distance;p.target=r.close+sign*2.2*distance;
        p.firstTarget=p.entry+sign*distance;
        p.leverage=FUTURES.equals(market)&&vol<=.025?2:1;
        if(p.stop<=0||p.target<=0||p.low<=0){p.side="WAIT";p.reason="سطوح معتبر نیست";return p;}
        p.reason="هم‌جهتی EMA، RSI، MACD، حجم و ADX؛ سناریوی آزمایشی.";
        return p;
    }
}
