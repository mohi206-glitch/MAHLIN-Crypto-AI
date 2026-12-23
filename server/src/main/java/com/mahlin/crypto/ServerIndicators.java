package com.mahlin.crypto;

import java.util.*;

/** Closed-candle, causal indicators. The cloud displayed at t comes from t-26. */
final class ServerIndicators {
    static final String UP="UP",DOWN="DOWN",RANGE="RANGE",VOLATILE="VOLATILE",TRANSITION="TRANSITION";
    static final List<String> REGIMES=List.of(UP,DOWN,RANGE,VOLATILE,TRANSITION);
    record Values(double tenkan,double kijun,double spanA,double spanB,double slowK,double slowD){}
    record Context(Indicators.Result r,Values values,double adx,String regime,int ich,int bands,int rsi,int stoch,int bandReverse,int stochReverse){}
    static double mid(Indicators.Candle[] b,int at,int len){
        if(at-len+1<0)return Double.NaN;
        double hi=Double.NEGATIVE_INFINITY,lo=Double.POSITIVE_INFINITY;
        for(int i=at-len+1;i<=at;i++){hi=Math.max(hi,b[i].high);lo=Math.min(lo,b[i].low);}
        return (hi+lo)/2;
    }
    static double rawK(Indicators.Candle[] b,int at){
        if(at<13)return Double.NaN;
        double hi=Double.NEGATIVE_INFINITY,lo=Double.POSITIVE_INFINITY;
        for(int i=at-13;i<=at;i++){hi=Math.max(hi,b[i].high);lo=Math.min(lo,b[i].low);}
        return hi==lo?50:100*(b[at].close-lo)/(hi-lo);
    }
    static double k(Indicators.Candle[] b,int at){return at<15?Double.NaN:(rawK(b,at)+rawK(b,at-1)+rawK(b,at-2))/3;}
    static double d(Indicators.Candle[] b,int at){return at<17?Double.NaN:(k(b,at)+k(b,at-1)+k(b,at-2))/3;}
    static Values at(Indicators.Candle[] b,int t){
        if(t<0||t>=b.length)throw new IllegalArgumentException("Invalid candle index");
        return new Values(mid(b,t,9),mid(b,t,26),t<51?Double.NaN:(mid(b,t-26,9)+mid(b,t-26,26))/2,t<77?Double.NaN:mid(b,t-26,52),k(b,t),d(b,t));
    }
    static Context context(Indicators.Result r){
        var b=r.candles;int t=b.length-1;Values v=at(b,t);
        double adx=ExtraIndicators.calculate(r).adx,vol=r.atr/r.close;
        String regime=!Double.isFinite(vol)||vol>.035?VOLATILE:!Double.isFinite(adx)?TRANSITION:adx<20?RANGE:r.close>r.ema20&&r.ema20>r.ema50?UP:r.close<r.ema20&&r.ema20<r.ema50?DOWN:TRANSITION;
        int ich=r.close>Math.max(v.spanA,v.spanB)&&v.tenkan>v.kijun?1:r.close<Math.min(v.spanA,v.spanB)&&v.tenkan<v.kijun?-1:0;
        double mean=(r.upperLine[t]+r.lowerLine[t])/2,prevMean=(r.upperLine[t-1]+r.lowerLine[t-1])/2;
        int bands=r.close>mean&&r.close<=r.bollUpper&&mean>prevMean?1:r.close<mean&&r.close>=r.bollLower&&mean<prevMean?-1:0;
        int rsi=r.rsi>=52&&r.rsi<=68?1:r.rsi>=32&&r.rsi<=48?-1:0;
        int stoch=v.slowK>v.slowD&&v.slowK>=25&&v.slowK<=85?1:v.slowK<v.slowD&&v.slowK>=15&&v.slowK<=75?-1:0;
        double pk=k(b,t-1),pd=d(b,t-1);
        int br=r.closes[t-1]<r.lowerLine[t-1]&&r.close>=r.bollLower&&r.close<mean?1:r.closes[t-1]>r.upperLine[t-1]&&r.close<=r.bollUpper&&r.close>mean?-1:0;
        int sr=pk<=pd&&v.slowK>v.slowD&&pk<25&&v.slowK<35?1:pk>=pd&&v.slowK<v.slowD&&pk>75&&v.slowK>65?-1:0;
        return new Context(r,v,adx,regime,ich,bands,rsi,stoch,br,sr);
    }
    static String label(String regime){return switch(regime){case UP->"روند صعودی";case DOWN->"روند نزولی";case RANGE->"رنج";case VOLATILE->"نوسان شدید";default->"گذار / نامشخص";};}
    static String direction(int x){return x==1?"LONG":x==-1?"SHORT":"WAIT";}
    static int agree(int... a){int v=a[0];for(int x:a)if(x!=v)return 0;return v;}
    static PaperSignal.Plan plan(String symbol,String market,String frame,Context c,String rule){
        Indicators.Result r=c.r;
        PaperSignal.Plan base=PaperSignal.evaluate(symbol,market,frame,r);
        if("BASE".equals(rule))return base;
        PaperSignal.Plan p=new PaperSignal.Plan();p.symbol=symbol;p.market=market;p.frame=frame;p.candleTime=r.time;p.expires=r.time+PaperSignal.period(frame)+60000;p.side="WAIT";p.leverage=1;p.atr=r.atr;p.regime=label(c.regime);p.adx=Double.isFinite(c.adx)?c.adx:0;
        p.reason="WAIT • شرایط "+rule+" کامل نیست";
        double vol=r.atr/r.close;
        if(!Double.isFinite(vol)||vol<.001||vol>.035||!Double.isFinite(c.adx)||!Double.isFinite(r.volumeRatio)||r.volumeRatio<.65){p.reason="WAIT • نوسان یا حجم خارج از مدل";return p;}
        boolean reversal=rule.equals("B_REV")||rule.equals("S_REV");
        if(reversal?c.adx>=25:c.adx<20){p.reason="WAIT • قدرت روند با راهبرد هم‌خوان نیست";return p;}
        int dir=switch(rule){
            case "I"->c.ich;case "B"->c.bands;case "R"->c.rsi;case "S"->c.stoch;
            case "ALL"->agree(c.ich,c.bands,c.rsi,c.stoch);case "IS"->agree(c.ich,c.stoch);case "IB"->agree(c.ich,c.bands);
            case "B_REV"->c.bandReverse;case "S_REV"->c.stochReverse;
            case "BASE_IBS"->base.eligible()?agree(base.direction(),c.ich,c.bands,c.stoch):0;
            default->throw new IllegalArgumentException("Unknown shadow rule");
        };
        if(dir==0||dir<0&&market.equals(PaperSignal.SPOT))return p;
        if("BASE_IBS".equals(rule)){base.reason+=" • فیلتر هم‌جهتی I+B+S";return base;}
        p.side=direction(dir);p.entry=r.close;double distance=1.6*r.atr,zone=Math.min(.35*r.atr,.004*r.close);
        p.low=r.close-zone;p.high=r.close+zone;p.stop=r.close-dir*distance;p.target=r.close+dir*2.2*distance;p.firstTarget=r.close+dir*distance;
        p.leverage=market.equals(PaperSignal.FUTURES)&&vol<=.025?2:1;
        p.reason="آزمایش سایه‌ای "+rule+" • "+label(c.regime);if(!p.eligible()){p.side="WAIT";p.reason="WAIT • سطوح نامعتبر";}
        return p;
    }
}
