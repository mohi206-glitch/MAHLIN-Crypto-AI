package com.mahlin.crypto;

/** Additional descriptive indicators; shared by Windows/web and Android. */
final class ExtraIndicators {
    static final class Values {
        final double adx, vwap20, obvDelta20, stochRsi;
        Values(double a,double v,double o,double s){adx=a;vwap20=v;obvDelta20=o;stochRsi=s;}
    }
    static double adx(Indicators.Candle[] c) {
        final int period=14;
        if(c.length<2*period+1)throw new IllegalArgumentException("ADX needs 29 closed candles");
        double tr=0,plus=0,minus=0,adx=0;int dxCount=0;
        for(int i=1;i<c.length;i++){
            double up=c[i].high-c[i-1].high,down=c[i-1].low-c[i].low;
            double p=up>down&&up>0?up:0,m=down>up&&down>0?down:0;
            double t=Math.max(c[i].high-c[i].low,Math.max(Math.abs(c[i].high-c[i-1].close),Math.abs(c[i].low-c[i-1].close)));
            if(i<=period){tr+=t;plus+=p;minus+=m;}else{tr=tr-tr/period+t;plus=plus-plus/period+p;minus=minus-minus/period+m;}
            if(i<period)continue;
            double dx=tr>0&&plus+minus>0?100*Math.abs(plus-minus)/(plus+minus):0;
            if(dxCount<period){adx+=dx/period;dxCount++;}else adx=(adx*(period-1)+dx)/period;
        }
        return adx;
    }
    static Values calculate(Indicators.Result r){
        Indicators.Candle[] c=r.candles;int n=c.length;
        double pv=0,v=0,obv=0;
        for(int i=n-20;i<n;i++){
            pv+=(c[i].high+c[i].low+c[i].close)/3*c[i].volume;v+=c[i].volume;
            obv+=Math.signum(c[i].close-c[i-1].close)*c[i].volume;
        }
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(int i=n-14;i<n;i++){lo=Math.min(lo,r.rsiLine[i]);hi=Math.max(hi,r.rsiLine[i]);}
        return new Values(adx(c),v>0?pv/v:Double.NaN,obv,hi>lo?100*(r.rsi-lo)/(hi-lo):Double.NaN);
    }
}
