package com.mahlin.crypto;
import java.util.List;

final class Indicators {
    static class Candle {
        final double high,low,close,volume;final long time;
        Candle(double h,double l,double c,double v,long t){high=h;low=l;close=c;volume=v;time=t;}
    }
    static class Result {
        double close,rsi,ema20,ema50,macd,signal,support,resistance,volumeRatio,change;
        int risk; boolean breakDown;
        long time; double[] closes;
    }
    static Result calculate(List<Candle> rows){
        int n=rows.size();
        if(n<55)throw new IllegalArgumentException("Need 55 closed candles");
        double[] close=new double[n];
        for(int i=0;i<n;i++){
            Candle c=rows.get(i);
            if(!Double.isFinite(c.high)||!Double.isFinite(c.low)||!Double.isFinite(c.close)||
               !Double.isFinite(c.volume)||c.low<=0||c.high<c.low||c.close<c.low||c.close>c.high||c.volume<0||
               (i>0&&c.time<=rows.get(i-1).time))throw new IllegalArgumentException("Bad candles");
            close[i]=c.close;
        }
        Result r=new Result();r.closes=close;
        r.close=close[n-1];r.time=rows.get(n-1).time;
        r.change=100*(r.close/close[n-2]-1);
        double[] e12=ema(close,12),e26=ema(close,26),m=new double[n];
        for(int i=0;i<n;i++)m[i]=e12[i]-e26[i];
        r.ema20=ema(close,20)[n-1];r.ema50=ema(close,50)[n-1];
        r.macd=m[n-1];r.signal=ema(m,9)[n-1];
        r.rsi=rsi(close);
        r.support=Double.POSITIVE_INFINITY;r.resistance=0;double v=0;
        for(int i=n-21;i<n-1;i++){Candle c=rows.get(i);r.support=Math.min(r.support,c.low);r.resistance=Math.max(r.resistance,c.high);v+=c.volume;}
        r.volumeRatio=v>0?rows.get(n-1).volume/(v/20):Double.NaN;
        r.breakDown=r.close<r.support;
        if(r.close<r.ema20)r.risk++;
        if(r.ema20<r.ema50)r.risk++;
        if(r.macd<r.signal)r.risk++;
        if(r.rsi<40)r.risk++;
        if(r.breakDown)r.risk+=2;
        if(r.change<0&&r.volumeRatio>1.5)r.risk++;
        return r;
    }
    static double[] ema(double[] a,int p){
        double[] e=new double[a.length];e[0]=a[0];double k=2.0/(p+1);
        for(int i=1;i<a.length;i++)e[i]=a[i]*k+e[i-1]*(1-k);
        return e;
    }
    static double rsi(double[] a){
        int p=14;double gain=0,loss=0;
        for(int i=1;i<=p;i++){double x=a[i]-a[i-1];gain+=Math.max(0,x);loss+=Math.max(0,-x);}
        gain/=p;loss/=p;
        for(int i=p+1;i<a.length;i++){double x=a[i]-a[i-1];gain=(gain*(p-1)+Math.max(0,x))/p;loss=(loss*(p-1)+Math.max(0,-x))/p;}
        return loss==0?(gain==0?50:100):100-100/(1+gain/loss);
    }
}
