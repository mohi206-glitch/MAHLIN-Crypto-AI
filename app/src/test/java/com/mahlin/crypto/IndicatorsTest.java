package com.mahlin.crypto;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class IndicatorsTest {
    private List<Indicators.Candle> series(double slope){
        List<Indicators.Candle> x=new ArrayList<>();
        for(int i=0;i<100;i++){double c=200+i*slope;x.add(new Indicators.Candle(c+1,c-1,c,10,i+1));}
        return x;
    }
    @Test public void risingAndFallingRsi(){
        assertEquals(100,Indicators.calculate(series(1)).rsi,0.001);
        assertEquals(0,Indicators.calculate(series(-1)).rsi,0.001);
        assertEquals(50,Indicators.calculate(series(0)).rsi,0.001);
    }
    @Test public void breakdownExcludesLatestCandle(){
        List<Indicators.Candle> x=series(0);
        x.set(99,new Indicators.Candle(181,179,180,30,100));
        Indicators.Result r=Indicators.calculate(x);
        assertTrue(r.breakDown);assertEquals(199,r.support,0.001);
        assertEquals(3,r.volumeRatio,0.001);assertTrue(r.risk>=5);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsShortHistory(){
        Indicators.calculate(series(1).subList(0,20));
    }
    @Test public void atrBollingerMacdFlatVector(){
        Indicators.Result r=Indicators.calculate(series(0));
        assertEquals(2,r.atr,1e-10);assertEquals(200,r.bollUpper,1e-8);assertEquals(200,r.bollLower,1e-8);
        assertEquals(0,r.macdHistogram,1e-10);assertEquals(50,r.rsiLine[99],1e-10);
        assertEquals(100,r.candles.length);assertEquals(0,r.risk);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsCandleWithOpenOutsideRange(){
        List<Indicators.Candle> x=series(0);x.set(99,new Indicators.Candle(210,201,199,200,10,100));
        Indicators.calculate(x);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsMissingBar(){
        List<Indicators.Candle> x=series(0);x.remove(20);Indicators.validateSpacing(x,1);
    }
    @Test public void continuousCandlesAccepted(){Indicators.validateSpacing(series(0),1);}
    @Test public void consistentPositiveMacdAndBollinger(){
        Indicators.Result r=Indicators.calculate(series(1));
        assertTrue(r.macd>0);assertTrue(r.bollUpper>r.bollLower);assertTrue(r.atr>0);
        assertEquals(r.rsi,r.rsiLine[99],0);assertEquals(r.macd-r.signal,r.macdHistogram,0);
    }
}

