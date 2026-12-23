package com.mahlin.crypto;

import java.util.*;

/** 3.3 isolated structural research. Uses closed bars only; has no Account or order interface. */
final class ServerResearch {
    static final long STEP=900000L, HOUR=4*STEP, FOUR=16*STEP;
    static final int WARMUP=64, HORIZON=32;
    static final String[] SYMBOLS={"BTCUSDT","ETHUSDT","SOLUSDT","ADAUSDT","DOGEUSDT","XRPUSDT","AVAXUSDT","LINKUSDT","LTCUSDT","BCHUSDT","DOTUSDT","TRXUSDT"};
    static final int[] LOOK={12,24,48};
    static final double BASE_COST=.0015, EXTRA_COST=.0005, FUND=.0001;
    record Bar(long time,double open,double high,double low,double close,double volume,double quote){
        Bar{if(time<=0||!Double.isFinite(open)||!Double.isFinite(high)||!Double.isFinite(low)||!Double.isFinite(close)||!Double.isFinite(volume)||!Double.isFinite(quote)||low<=0||low>Math.min(open,close)||high<Math.max(open,close)||volume<0||quote<0)throw new IllegalArgumentException("Invalid research candle");}
    }
    static void validate(Bar[] b,long step){
        if(b==null||b.length<WARMUP)throw new IllegalArgumentException("Insufficient closed candles");
        for(int i=0;i<b.length;i++)if((b[i].time+1)%step!=0||i>0&&b[i].time-b[i-1].time!=step)throw new IllegalArgumentException("Missing or misaligned candle");
    }
    static Bar[] aggregate(Bar[] b,int group){
        long step=group*STEP;ArrayList<Bar> out=new ArrayList<>();
        for(int i=0;i+group<=b.length;){
            if((b[i].time-STEP+1)%step!=0){i++;continue;}
            long end=b[i].time+(group-1)*STEP;
            if(b[i+group-1].time!=end)throw new IllegalArgumentException("Gap in aggregation");
            double hi=0,lo=Double.MAX_VALUE,v=0,q=0;
            for(int j=i;j<i+group;j++){hi=Math.max(hi,b[j].high);lo=Math.min(lo,b[j].low);v+=b[j].volume;q+=b[j].quote;}
            out.add(new Bar(end,b[i].open,hi,lo,b[i+group-1].close,v,q));i+=group;
        }return out.toArray(Bar[]::new);
    }
    static int at(Bar[] b,long time){
        int l=0,h=b.length;while(l<h){int m=(l+h)>>>1;if(b[m].time<=time)l=m+1;else h=m;}return l-1;
    }
    static double ema(Bar[] b,int i,int n){
        double x=b[i-WARMUP+1].close,a=2d/(n+1);for(int j=i-WARMUP+2;j<=i;j++)x+=a*(b[j].close-x);return x;
    }
    static double atr(Bar[] b,int i){
        double x=0;for(int j=i-13;j<=i;j++)x+=Math.max(b[j].high-b[j].low,Math.max(Math.abs(b[j].high-b[j-1].close),Math.abs(b[j].low-b[j-1].close)));return x/14;
    }
    static double clip(double x){return Math.max(-4,Math.min(4,x));}
    static int trend(Bar[] b,int i,double a){
        double e=ema(b,i,20),s=ema(b,i,50),prev=ema(b,i-3,20);
        return e-s>.15*a&&e>prev&&b[i].close>e?1:s-e>.15*a&&e<prev&&b[i].close<e?-1:0;
    }
    record Feature(long time,double close,double atr,double relVol,double turnover,double efficiency,double h4gap,double h1gap,double candle,double impulse,int higher,int hour,String regime,int[] breakout,int[] pullback,int[] reversal,double support,double resistance){}
    static Feature feature(Bar[] b,int i,Bar[] h,int j,Bar[] f,int k){
        if(i<WARMUP+3||j<WARMUP+3||k<WARMUP+3)return null;
        Bar c=b[i],p=b[i-1];
        // Last higher bar must be closed; anything older than one full frame also fails closed.
        if(h[j].time>c.time||f[k].time>c.time||c.time-h[j].time>=HOUR||c.time-f[k].time>=FOUR)throw new IllegalArgumentException("Future/stale higher bar");
        double a=atr(b,i),a1=atr(h,j),a4=atr(f,k);
        if(a<=0||a1<=0||a4<=0)return null;
        double q=0,v=0,travel=0;for(int z=i-20;z<i;z++){q+=b[z].quote;v+=b[z].volume;}
        for(int z=i-19;z<=i;z++)travel+=Math.abs(b[z].close-b[z-1].close);
        double rv=v>0?c.volume/(v/20):0,eff=travel>0?Math.abs(c.close-b[i-20].close)/travel:0;
        int up=trend(f,k,a4),hour=trend(h,j,a1);
        String regime=a1/h[j].close>.035?"VOLATILE":up==1&&hour==1?"UP":up==-1&&hour==-1?"DOWN":up==0&&hour==0&&eff<.45?"RANGE":"TRANSITION";
        int[] bo=new int[3],pb=new int[3],rev=new int[3];double sup=0,res=0,e=ema(b,i,20);
        for(int l=0;l<LOOK.length;l++){
            double hi=0,lo=Double.MAX_VALUE;for(int z=i-LOOK[l];z<i;z++){hi=Math.max(hi,b[z].high);lo=Math.min(lo,b[z].low);}
            if(l==1){sup=lo;res=hi;}
            bo[l]=c.close>hi+.05*a&&p.close<=hi&&c.close>c.open?1:c.close<lo-.05*a&&p.close>=lo&&c.close<c.open?-1:0;
            // Confirmed trend + touch of local EMA/support/reclaim; no future swing pivots.
            double width=hi-lo;
            pb[l]=c.low<=e+.15*a&&c.close>e&&c.close>c.open&&c.close>p.close&&c.low<=lo+.50*width&&c.low>=lo-.3*a?1:c.high>=e-.15*a&&c.close<e&&c.close<c.open&&c.close<p.close&&c.high>=hi-.50*width&&c.high<=hi+.3*a?-1:0;
            rev[l]=c.low<lo&&c.close>lo&&c.close>c.open&&c.close<hi-.25*width?1:c.high>hi&&c.close<hi&&c.close<c.open&&c.close>lo+.25*width?-1:0;
        }
        return new Feature(c.time,c.close,a,rv,q/20,eff,(ema(f,k,20)-ema(f,k,50))/a4,(ema(h,j,20)-ema(h,j,50))/a1,(c.close-c.open)/a,(c.close-b[i-4].close)/a,up,hour,regime,bo,pb,rev,sup,res);
    }
    record Config(String family,int look,double volume,double stop,double target,boolean trail,double probability){}
    static List<Config> grid(){
        List<Config> all=new ArrayList<>();for(String family:List.of("BREAKOUT","PULLBACK","SWEEP"))for(int l=0;l<3;l++)for(double v:new double[]{.85,1.3})for(double s:new double[]{1.2,1.8,2.4})for(double t:new double[]{1.5,2.5,3.5})for(boolean trail:new boolean[]{false,true})for(double prob:new double[]{0,.45,.55})all.add(new Config(family,l,v,s,t,trail,prob));return all;
    }
    static double[] inputs(Feature f,int dir){
        return new double[]{1,clip(dir*f.h4gap),clip(dir*f.h1gap),clip(Math.log(Math.max(.05,f.relVol))),clip(f.efficiency*4-1),clip(dir*f.candle),clip(dir*f.impulse),clip(f.atr/f.close*200-1),f.regime.equals("RANGE")?1:0,clip(Math.log(Math.max(1,f.turnover)/100000))};
    }
    static double probability(Feature f,int dir,double[] weights){
        if(weights==null||weights.length!=10)return Double.NaN;
        double[] x=inputs(f,dir);double z=0;for(int i=0;i<x.length;i++){if(!Double.isFinite(weights[i]))return Double.NaN;z+=weights[i]*x[i];}
        return 1/(1+Math.exp(-Math.max(-30,Math.min(30,z))));
    }
    static int direction(Feature f,Config c,boolean futures,double probability){
        if(f==null||f.atr/f.close<.001||f.atr/f.close>.025||f.turnover<25000||f.relVol<c.volume||f.regime.equals("VOLATILE")||f.regime.equals("TRANSITION"))return 0;
        int dir=switch(c.family){case "BREAKOUT"->f.breakout[c.look];case "PULLBACK"->f.pullback[c.look];case "SWEEP"->f.reversal[c.look];default->0;};
        if(dir==0||dir<0&&!futures||c.family.equals("SWEEP")&&!f.regime.equals("RANGE")||!c.family.equals("SWEEP")&&(f.higher!=dir||f.hour!=dir))return 0;
        if(c.probability>0&&(!Double.isFinite(probability)||probability<c.probability))return 0;
        return dir;
    }
    record Plan(int direction,double entry,double stop,double target,double notional,double risk,double probability){}
    static Plan plan(Feature f,Config c,int dir,double open,double equity,double free,double openRisk,double probability){
        if(f==null||Math.abs(dir)!=1||!Double.isFinite(open)||open<=0||!Double.isFinite(equity)||!Double.isFinite(free)||!Double.isFinite(openRisk)||equity<=0||free<=0||openRisk<0||Math.abs(open-f.close)>.5*f.atr)return null;
        double stop=f.close-dir*c.stop*f.atr,target=f.close+dir*c.stop*c.target*f.atr;
        if(stop<=0||target<=0||dir*(open-stop)<=0||dir*(target-open)<=0)return null;
        // Reserve stressed fees/slip and one funding interval in sizing; use no leverage for research.
        double cost=BASE_COST+EXTRA_COST,riskPer=(dir*(open-stop)+cost*(open+stop))/open+2*FUND;
        double rewardPer=(dir*(target-open)-cost*(open+target))/open-2*FUND;
        if(riskPer<=0||rewardPer/riskPer<1.1)return null;
        double n=Math.min(Math.min(.25*equity,free/(1+cost)),Math.min(.005*equity,.015*equity-openRisk)/riskPer);
        if(!Double.isFinite(n)||n<10)return null;
        return new Plan(dir,open,stop,target,n,n*riskPer,probability);
    }
    static double trail(double stop,int dir,double close,double atr){double next=close-dir*1.5*atr;return dir==1?Math.max(stop,next):Math.min(stop,next);}
    // The classification target is fixed independently of grid: positive net outcome within 32 bars,
    // target=2R, stop=1.8 ATR, entry next open; ambiguous OHLC adverse side first.
    static int label(Bar[] bars,int i,Feature f,int dir,int cutoff){
        if(i+HORIZON>=cutoff||i+HORIZON>=bars.length)return -1;
        double entry=bars[i+1].open,stop=f.close-dir*1.8*f.atr,target=f.close+dir*3.6*f.atr;
        if(Math.abs(entry-f.close)>.5*f.atr||dir*(entry-stop)<=0||dir*(target-entry)<=0||stop<=0||target<=0)return -1;
        for(int j=i+1;j<=i+HORIZON;j++){Bar b=bars[j];if(dir*(b.open-stop)<=0)return 0;if(dir*(b.open-target)>=0)return dir*(target-entry)>.004*(target+entry)/2?1:0;
            if(dir*((dir==1?b.low:b.high)-stop)<=0)return 0;
            if(dir*((dir==1?b.high:b.low)-target)>=0)return dir*(target-entry)>.004*(target+entry)/2?1:0;}
        double close=bars[i+HORIZON].close;return dir*(close-entry)>.004*(entry+close)/2?1:0;
    }
    static double[] train(List<double[]> xs,List<Integer> ys){
        if(xs.size()!=ys.size()||xs.size()<500||ys.stream().filter(y->y==1).count()<50||ys.stream().filter(y->y==0).count()<50)return null;
        double[] w=new double[10];
        for(int epoch=0;epoch<120;epoch++){double[] g=new double[w.length];for(int i=0;i<xs.size();i++){double[] x=xs.get(i);double z=0;for(int j=0;j<w.length;j++)z+=w[j]*x[j];double err=1/(1+Math.exp(-Math.max(-30,Math.min(30,z))))-ys.get(i);for(int j=0;j<w.length;j++)g[j]+=err*x[j];}
            for(int j=0;j<w.length;j++)w[j]-=.15*(g[j]/xs.size()+(j==0?0:.01*w[j]));}
        return w;
    }
    static boolean qualifies(int count,double net,double stress,double factor,double dd,int positiveRegimes){
        return count>=300&&Double.isFinite(net)&&net>0&&Double.isFinite(stress)&&stress>0&&Double.isFinite(factor)&&factor>=1.5&&Double.isFinite(dd)&&dd<=10&&positiveRegimes>=2;
    }
}
