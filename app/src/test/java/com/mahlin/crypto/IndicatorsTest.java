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
}
