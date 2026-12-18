package com.mahlin.crypto;
import java.util.List;

final class Indicators {
    static class Candle {
        final double open,high,low,close,volume;final long time;
        Candle(double h,double l,double c,double v,long t){this(c,h,l,c,v,t);}
        Candle(double o,double h,double l,double c,double v,long t){open=o;high=h;low=l;close=c;volume=v;time=t;}
    }
    static class Result {
        double close,rsi,ema20,ema50,macd,signal,support,resistance,volumeRatio,change,atr,drawdown;
        int risk; boolean breakDown; String reasons="";
        long time; double[] closes,ema20Line,ema50Line,rsiLine,macdLine,signalLine,upperLine,lowerLine; Candle[] candles;
        double bollUpper,bollLower,macdHistogram;
    }
    static void validateSpacing(List<Candle> rows,long period){
        if(period<=0)throw new IllegalArgumentException("Invalid interval");
        for(int i=1;i<rows.size();i++)if(rows.get(i).time-rows.get(i-1).time!=period)
            throw new IllegalArgumentException("Missing or irregular candles");
    }
    static void reason(Result r,String label,int points){r.risk+=points;r.reasons+=(r.reasons.isEmpty()?"":"\n")+label+" (+"+points+")";}
    static Result calculate(List<Candle> rows){
        int n=rows.size();
        if(n<55)throw new IllegalArgumentException("Need 55 closed candles");
        double[] close=new double[n];
        for(int i=0;i<n;i++){
            Candle c=rows.get(i);
            if(!Double.isFinite(c.open)||c.open<c.low||c.open>c.high||!Double.isFinite(c.high)||!Double.isFinite(c.low)||!Double.isFinite(c.close)||
               !Double.isFinite(c.volume)||c.low<=0||c.high<c.low||c.close<c.low||c.close>c.high||c.volume<0||
               (i>0&&c.time<=rows.get(i-1).time))throw new IllegalArgumentException("Bad candles");
            close[i]=c.close;
        }
        Result r=new Result();r.closes=close;r.candles=rows.toArray(new Candle[0]);
        r.close=close[n-1];r.time=rows.get(n-1).time;
        r.change=100*(r.close/close[n-2]-1);
        double[] e12=ema(close,12),e26=ema(close,26),m=new double[n];
        for(int i=0;i<n;i++)m[i]=e12[i]-e26[i];
        r.ema20Line=ema(close,20);r.ema50Line=ema(close,50);
        r.ema20=r.ema20Line[n-1];r.ema50=r.ema50Line[n-1];
        r.macdLine=m;r.signalLine=ema(m,9);r.macd=m[n-1];r.signal=r.signalLine[n-1];r.macdHistogram=r.macd-r.signal;
        r.rsiLine=rsiSeries(close);r.rsi=r.rsiLine[n-1];
        r.upperLine=new double[n];r.lowerLine=new double[n];
        java.util.Arrays.fill(r.upperLine,Double.NaN);java.util.Arrays.fill(r.lowerLine,Double.NaN);
        for(int i=19;i<n;i++){
            double mean=0,variance=0;
            for(int j=i-19;j<=i;j++)mean+=close[j]/20;
            for(int j=i-19;j<=i;j++)variance+=(close[j]-mean)*(close[j]-mean)/20;
            double dev=2*Math.sqrt(variance);r.upperLine[i]=mean+dev;r.lowerLine[i]=mean-dev;
        }
        r.bollUpper=r.upperLine[n-1];r.bollLower=r.lowerLine[n-1];
        r.support=Double.POSITIVE_INFINITY;r.resistance=0;double v=0;
        for(int i=n-21;i<n-1;i++){Candle c=rows.get(i);r.support=Math.min(r.support,c.low);r.resistance=Math.max(r.resistance,c.high);v+=c.volume;}
        r.volumeRatio=v>0?rows.get(n-1).volume/(v/20):Double.NaN;
        r.breakDown=r.close<r.support;
        if(r.close<r.ema20)reason(r,"قیمت زیر EMA20",1);
        if(r.ema20<r.ema50)reason(r,"EMA20 زیر EMA50",1);
        if(r.macd<r.signal)reason(r,"MACD زیر خط سیگنال",1);
        if(r.rsi<40)reason(r,"RSI زیر ۴۰",1);
        if(r.breakDown)reason(r,"شکست کف ۲۰ کندل قبلی",2);
        if(r.change<0&&r.volumeRatio>1.5)reason(r,"افت همراه با حجم بیش از ۱٫۵ برابر",1);
        double atr=0;
        for(int i=1;i<n;i++){
            Candle b=rows.get(i);
            double tr=Math.max(b.high-b.low,Math.max(Math.abs(b.high-close[i-1]),Math.abs(b.low-close[i-1])));
            if(i<=14){atr+=tr/14;}else{atr=(atr*13+tr)/14;}
        }
        r.atr=atr;
        double top=0;for(int i=n-20;i<n;i++)top=Math.max(top,rows.get(i).high);
        r.drawdown=100*(r.close/top-1);
        return r;
    }
    static double[] ema(double[] a,int p){
        double[] e=new double[a.length];e[0]=a[0];double k=2.0/(p+1);
        for(int i=1;i<a.length;i++)e[i]=a[i]*k+e[i-1]*(1-k);
        return e;
    }
    static double rsi(double[] a){return rsiSeries(a)[a.length-1];}
    static double[] rsiSeries(double[] a){
        double[] out=new double[a.length];java.util.Arrays.fill(out,Double.NaN);
        int p=14;double gain=0,loss=0;
        for(int i=1;i<=p;i++){double x=a[i]-a[i-1];gain+=Math.max(0,x);loss+=Math.max(0,-x);}
        gain/=p;loss/=p;out[p]=rsiFrom(gain,loss);
        for(int i=p+1;i<a.length;i++){double x=a[i]-a[i-1];gain=(gain*(p-1)+Math.max(0,x))/p;loss=(loss*(p-1)+Math.max(0,-x))/p;out[i]=rsiFrom(gain,loss);}
        return out;
    }
    static double rsiFrom(double g,double l){return l==0?(g==0?50:100):100-100/(1+g/l);}
}

