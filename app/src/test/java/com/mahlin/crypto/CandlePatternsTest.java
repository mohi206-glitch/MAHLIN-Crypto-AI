package com.mahlin.crypto;
import org.junit.Test;
import static org.junit.Assert.*;
public class CandlePatternsTest {
    static Indicators.Candle c(double o,double h,double l,double close,int i){return new Indicators.Candle(o,h,l,close,1000,PaperTradingTest.NOW+i*3600000L);}
    @Test public void lowerWickDependsOnPriorTrend(){
        Indicators.Candle hammer=c(100,100.4,98,100.35,4);
        Indicators.Candle[] down={c(105,105,104,104,0),c(104,104,103,103,1),c(103,103,102,102,2),c(102,102,101,101,3),hammer};
        assertEquals("HAMMER",CandlePatterns.detect(down,4).code);
        assertEquals(1,CandlePatterns.detect(down,4).bias);
        Indicators.Candle[] up={c(97,98,97,98,0),c(98,99,98,99,1),c(99,100,99,100,2),c(100,101,100,101,3),hammer};
        assertEquals("HANGING_MAN",CandlePatterns.detect(up,4).code);
        assertEquals(-1,CandlePatterns.detect(up,4).bias);
        assertEquals("LOWER_WICK",CandlePatterns.detect(new Indicators.Candle[]{hammer},0).code);
    }
    @Test public void dojiAndEngulfAreDistinct(){
        Indicators.Candle[] candles={c(105,105,104,104,0),c(104,104,103,103,1),c(103,103,102,102,2),c(102,102.2,100.8,101,3),c(100.9,102.6,100.7,102.5,4),c(102,104,100,102.01,5)};
        assertEquals("BULL_ENGULF",CandlePatterns.detect(candles,4).code);
        assertEquals("DOJI",CandlePatterns.detect(candles,5).code);
        assertEquals("BULL_ENGULF",CandlePatterns.detect(java.util.Arrays.copyOf(candles,5),4).code);
    }
    @Test public void ambiguousHistoricalCandleChecksStopBeforeTarget(){
        long now=PaperTradingTest.NOW;
        PaperLedger.Account a=new PaperLedger.Account();PaperSignal.Plan p=PaperTradingTest.plan(true,PaperSignal.SPOT);
        PaperLedger.open(a,p,PaperTradingTest.q(p.market,100,now),100,"MANUAL",now);
        Indicators.Candle k=new Indicators.Candle(100,p.target+1,p.stop-1,102,100,now+3600000L);
        PaperBacktest.bar(a,p.symbol,p.market,k,now+1);
        assertTrue(a.open.isEmpty());assertEquals(1,a.history.size());assertTrue(a.history.get(0).pnl<0);
    }
}
