package com.mahlin.crypto;
import java.util.*;
/** Small historical replay of closed bars, not a forward prediction or exchange execution. */
final class PaperBacktest {
    static class Result {
        int bars,signals,entries,rejected,exits;
        double equity,net,drawdown,winRate,expectancy; Double profitFactor; int completed;
        boolean managed;
    }
    static PaperMarket.Price quote(String symbol,String market,double price,long time){return new PaperMarket.Price(symbol,market,price,time);}
    static void bar(PaperLedger.Account a,String symbol,String market,Indicators.Candle k,long openTime){
        long t=k.time;
        PaperLedger.mark(a,quote(symbol,market,k.open,openTime),openTime);
        if(a.open.isEmpty())return;
        PaperLedger.Position p=a.open.get(0);
        double adverse=p.direction()==1?k.low:k.high, favorable=p.direction()==1?k.high:k.low;
        // Ambiguous OHLC path: existing stop is evaluated before favorable targets.
        if(p.direction()*(adverse-p.stop)<=0){PaperLedger.mark(a,quote(symbol,market,p.stop,t),t);return;}
        if(p.managed&&!p.firstTaken&&p.direction()*(favorable-p.firstTarget)>=0){
            PaperLedger.mark(a,quote(symbol,market,p.firstTarget,t),t);
            if(a.open.isEmpty())return;
            p=a.open.get(0);
            if(p.direction()*(adverse-p.stop)<=0){PaperLedger.mark(a,quote(symbol,market,p.stop,t),t);return;}
        }
        if(p.direction()*(favorable-p.target)>=0){PaperLedger.mark(a,quote(symbol,market,p.target,t),t);return;}
        PaperLedger.mark(a,quote(symbol,market,k.close,t),t);
    }
    static Result simulate(Indicators.Candle[] candles,String symbol,String market,String frame,boolean managed){
        if(candles==null||candles.length<56)throw new IllegalArgumentException("Need 56 closed bars");
        PaperLedger.Account a=new PaperLedger.Account();Result out=new Result();out.managed=managed;out.bars=candles.length;
        double peak=PaperLedger.INITIAL/2;long period=PaperSignal.period(frame);
        for(int i=55;i<candles.length;i++){
            if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Backtest interrupted");
            Indicators.Candle k=candles[i];long openTime=k.time-period+1;
            // Deliberately exclude k from indicators. A signal is acted on at the next open only.
            if(a.open.isEmpty()){
                Indicators.Result past=Indicators.calculate(Arrays.asList(candles).subList(0,i));
                PaperSignal.Plan plan=PaperSignal.evaluate(symbol,market,frame,past);
                if(plan.eligible()){
                    out.signals++;
                    try{PaperLedger.open(a,plan,quote(symbol,market,k.open,openTime),10,.5,"BACKTEST",managed,openTime);out.entries++;}
                    catch(IllegalArgumentException ex){out.rejected++;}
                }
            }
            bar(a,symbol,market,k,openTime);
            double equity=a.walletEquity(market);peak=Math.max(peak,equity);out.drawdown=Math.max(out.drawdown,100*(peak-equity)/peak);
        }
        out.exits=a.history.size();out.equity=a.walletEquity(market);out.net=out.equity-PaperLedger.INITIAL/2;
        Map<String,Double> groups=new HashMap<>();Set<String> complete=new HashSet<>();
        for(var p:a.history){groups.merge(p.id,p.pnl,Double::sum);if(!p.partial)complete.add(p.id);}
        double gains=0,losses=0;int wins=0;for(String id:complete){double x=groups.get(id);if(x>0){wins++;gains+=x;}else losses-=x;}
        out.completed=complete.size();out.winRate=out.completed==0?0:100d*wins/out.completed;out.expectancy=out.completed==0?0:(gains-losses)/out.completed;out.profitFactor=losses>0?gains/losses:null;return out;
    }
}
