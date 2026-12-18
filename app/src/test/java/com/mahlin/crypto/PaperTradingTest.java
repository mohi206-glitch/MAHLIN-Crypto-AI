package com.mahlin.crypto;
import org.junit.Test;
import static org.junit.Assert.*;

public class PaperTradingTest {
    static final long NOW=1700000000000L;
    static Indicators.Result indicators(boolean up){
        Indicators.Result r=new Indicators.Result();r.time=NOW-1000;r.close=100;r.atr=1;
        r.ema20=up?99:101;r.ema50=up?98:102;r.rsi=up?60:44;r.macd=up?2:-2;r.signal=up?1:-1;r.volumeRatio=1;r.risk=up?0:3;return r;
    }
    static PaperSignal.Plan plan(boolean up,String market){return PaperSignal.evaluate("BTCUSDT",market,"1h",indicators(up));}
    static PaperMarket.Price q(String market,double price,long time){return new PaperMarket.Price("BTCUSDT",market,price,time);}
    @Test public void qualifiesAndWaitsWithoutFabricatingShortSpot(){
        PaperSignal.Plan l=plan(true,PaperSignal.SPOT),s=plan(false,PaperSignal.FUTURES);
        assertTrue(l.eligible());assertEquals("LONG",l.side);assertEquals(1,l.leverage);assertTrue(l.stop<l.entry&&l.target>l.entry);
        assertTrue(s.eligible());assertEquals("SHORT",s.side);assertEquals(2,s.leverage);assertTrue(s.stop>s.entry&&s.target<s.entry);
        assertFalse(plan(false,PaperSignal.SPOT).eligible());
        Indicators.Result r=indicators(true);r.volumeRatio=.1;assertFalse(PaperSignal.evaluate("BTCUSDT",PaperSignal.SPOT,"1h",r).eligible());
        assertFalse(l.fresh(NOW+7200000));assertFalse(l.inZone(101));
    }
    @Test public void spotProfitAccountingAndDuplicateProtection(){
        PaperLedger.Account a=new PaperLedger.Account();PaperSignal.Plan p=plan(true,PaperSignal.SPOT);
        PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),100,"MANUAL",NOW);
        assertEquals(9899.9,a.cash,.00001);assertEquals(100.05,pos.entry,.00001);assertEquals(1,a.open.size());
        PaperLedger.Position closed=PaperLedger.close(a,pos.id,q(p.market,103,NOW+1000),"manual",NOW+1000);
        assertEquals(0,a.open.size());assertEquals(1,a.history.size());assertTrue(closed.pnl>0);assertEquals(10000+closed.pnl,a.cash,.00001);
        try{PaperLedger.open(a,p,q(p.market,100,NOW+2000),100,"MANUAL",NOW+2000);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void futuresShortTakesProfitAndStopsOnLoss(){
        PaperLedger.Account a=new PaperLedger.Account();PaperSignal.Plan p=plan(false,PaperSignal.FUTURES);
        PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),100,"AUTO",NOW);
        assertEquals(9899.8,a.cash,.00001);assertEquals(99.95,pos.entry,.00001);
        assertEquals(0,PaperLedger.mark(a,q(p.market,99,NOW+1000),NOW+1000));
        assertEquals(1,PaperLedger.mark(a,q(p.market,p.target-.2,NOW+2000),NOW+2000));assertTrue(a.history.get(0).pnl>0);
        PaperLedger.Account b=new PaperLedger.Account();PaperLedger.open(b,p,q(p.market,100,NOW),100,"AUTO",NOW);
        assertEquals(1,PaperLedger.mark(b,q(p.market,400,NOW+1000),NOW+1000));assertEquals(-100.2,b.history.get(0).pnl,.00001);assertEquals(9899.8,b.cash,.00001);
    }
    @Test public void rejectsStaleWrongMarketAndOutsideZone(){
        PaperSignal.Plan p=plan(true,PaperSignal.SPOT);
        for(PaperMarket.Price q:new PaperMarket.Price[]{q(p.market,105,NOW),q(p.market,100,NOW-121000),q(PaperSignal.FUTURES,100,NOW),q(p.market,Double.NaN,NOW)}){
            PaperLedger.Account a=new PaperLedger.Account();try{PaperLedger.open(a,p,q,100,"MANUAL",NOW);fail();}catch(IllegalArgumentException expected){}
            assertEquals(10000,a.cash,0);assertTrue(a.open.isEmpty());
        }
    }
}
