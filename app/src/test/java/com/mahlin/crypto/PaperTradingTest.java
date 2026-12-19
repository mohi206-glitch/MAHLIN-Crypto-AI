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
        PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),10,"MANUAL",NOW);
        assertEquals(189.99,a.cash,.00001);assertEquals(100.05,pos.entry,.00001);assertEquals(1,a.open.size());
        PaperLedger.Position closed=PaperLedger.close(a,pos.id,q(p.market,103,NOW+1000),"manual",NOW+1000);
        assertEquals(0,a.open.size());assertEquals(1,a.history.size());assertTrue(closed.pnl>0);assertEquals(200+closed.pnl,a.cash,.00001);
        try{PaperLedger.open(a,p,q(p.market,100,NOW+2000),10,"MANUAL",NOW+2000);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void futuresShortTakesProfitAndStopsOnLoss(){
        PaperLedger.Account a=new PaperLedger.Account();PaperSignal.Plan p=plan(false,PaperSignal.FUTURES);
        PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),10,"AUTO",NOW);
        assertEquals(189.98,a.cash,.00001);assertEquals(99.95,pos.entry,.00001);
        assertEquals(0,PaperLedger.mark(a,q(p.market,99,NOW+1000),NOW+1000));
        assertEquals(1,PaperLedger.mark(a,q(p.market,pos.target-.2,NOW+2000),NOW+2000));assertTrue(a.history.get(0).pnl>0);
        PaperLedger.Account b=new PaperLedger.Account();PaperLedger.open(b,p,q(p.market,100,NOW),10,"AUTO",NOW);
        assertEquals(1,PaperLedger.mark(b,q(p.market,400,NOW+1000),NOW+1000));assertEquals(-10.02,b.history.get(0).pnl,.00001);assertEquals(189.98,b.cash,.00001);
    }
    @Test public void rejectsStaleWrongMarketAndOutsideZone(){
        PaperSignal.Plan p=plan(true,PaperSignal.SPOT);
        for(PaperMarket.Price q:new PaperMarket.Price[]{q(p.market,105,NOW),q(p.market,100,NOW-121000),q(PaperSignal.FUTURES,100,NOW),q(p.market,Double.NaN,NOW)}){
            PaperLedger.Account a=new PaperLedger.Account();try{PaperLedger.open(a,p,q,100,"MANUAL",NOW);fail();}catch(IllegalArgumentException expected){}
            assertEquals(200,a.cash,0);assertTrue(a.open.isEmpty());
        }
    }
    @Test public void riskSizingIncludesCostsAndNeverExceedsBudget(){
        PaperLedger.Account a=new PaperLedger.Account();PaperSignal.Plan p=plan(false,PaperSignal.FUTURES);
        PaperMarket.Price q=q(p.market,100,NOW);
        double margin=PaperLedger.sizedMargin(a,p,q,1000,.25,false,NOW);
        assertTrue(margin<1000&&margin>=10);
        PaperLedger.Position pos=PaperLedger.open(a,p,q,1000,.25,"MANUAL",true,NOW);
        assertEquals(margin,pos.margin,0);assertTrue(pos.risk()<=.5);
        assertEquals(pos.risk(),margin*PaperLedger.riskPerMargin(p,q),1e-8);
        assertTrue(PaperLedger.netRewardRatio(p,q)>1);
    }
    @Test public void managedLongPartialBreakEvenThenTrailNeverLoosens(){
        PaperLedger.Account a=new PaperLedger.Account();PaperSignal.Plan p=plan(true,PaperSignal.SPOT);
        PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),10,"MANUAL",NOW);
        double origQty=pos.qty,origStop=pos.stop,origFee=pos.openFee;
        assertEquals(1,PaperLedger.mark(a,q(p.market,pos.firstTarget+.01,NOW+1000),NOW+1000));
        assertEquals(origQty/2,pos.qty,1e-9);assertEquals(origFee/2,pos.openFee,1e-9);
        assertTrue(pos.firstTaken&&pos.stop>origStop);assertTrue(a.history.get(0).partial);
        assertEquals(200+a.history.get(0).pnl,a.realized()+200,1e-8);
        assertTrue(Math.abs(pos.netAt(pos.breakEven()))<1e-8);
        double better=pos.target-.05;PaperLedger.mark(a,q(p.market,better,NOW+2000),NOW+2000);
        double stop=pos.stop;assertTrue(stop>=pos.breakEven());
        PaperLedger.mark(a,q(p.market,(better+stop)/2,NOW+3000),NOW+3000);assertEquals(stop,pos.stop,0);
        assertEquals(1,PaperLedger.mark(a,q(p.market,stop-.01,NOW+4000),NOW+4000));
        assertTrue(a.open.isEmpty());assertEquals(2,a.history.size());
        assertEquals(200+a.history.get(0).pnl+a.history.get(1).pnl,a.cash,1e-8);
    }
    @Test public void managedShortPartialAndBreakEvenAreSymmetric(){
        PaperLedger.Account a=new PaperLedger.Account();PaperSignal.Plan p=plan(false,PaperSignal.FUTURES);
        PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),10,"AUTO",NOW);
        double original=pos.stop;
        assertEquals(1,PaperLedger.mark(a,q(p.market,pos.firstTarget-.01,NOW+1000),NOW+1000));
        assertTrue(pos.firstTaken&&pos.stop<original);assertEquals(0,pos.netAt(pos.breakEven()),1e-8);
        double stop=pos.stop;PaperLedger.mark(a,q(p.market,(pos.firstTarget+stop)/2,NOW+2000),NOW+2000);assertTrue(pos.stop<=stop);
        PaperLedger.mark(a,q(p.market,pos.stop+.01,NOW+3000),NOW+3000);assertTrue(a.open.isEmpty());
        assertEquals(200+a.history.get(0).pnl+a.history.get(1).pnl,a.cash,1e-8);
    }
    @Test public void dailyBudgetPausesAutoAndRollsAtUtcMidnight(){
        PaperLedger.Account a=new PaperLedger.Account();PaperLedger.rollDay(a,NOW);
        assertEquals(4,PaperLedger.dailyLimit(a),1e-8);
        a.dayLoss=4;assertFalse(PaperLedger.autoBlock(a,NOW).isEmpty());
        PaperSignal.Plan p=plan(true,PaperSignal.SPOT);
        try{PaperLedger.open(a,p,q(p.market,100,NOW),100,.5,"AUTO",true,NOW);fail();}catch(IllegalArgumentException expected){}
        assertEquals(200,a.cash,0);
        PaperLedger.rollDay(a,NOW+PaperLedger.DAY);assertEquals(0,a.dayLoss,0);assertTrue(PaperLedger.autoBlock(a,NOW+PaperLedger.DAY).isEmpty());
    }
    @Test public void higherTimeframeFailsClosedAndReportUsesNetPartialExits(){
        PaperSignal.Plan p=plan(true,PaperSignal.SPOT);
        assertTrue(PaperSignal.confirmed(p,indicators(true),NOW));
        assertFalse(PaperSignal.confirmed(p,indicators(false),NOW));
        assertFalse(PaperSignal.confirmed(p,indicators(true),NOW+5*3600000L));
        PaperLedger.Account a=new PaperLedger.Account();PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),10,"MANUAL",NOW);
        PaperLedger.closeFraction(a,pos.id,q(p.market,101,NOW+1000),.5,"test partial",NOW+1000);
        PaperLedger.close(a,pos.id,q(p.market,99,NOW+2000),"test rest",NOW+2000);
        PaperReport.Report r=PaperReport.analyze(a,NOW+3000);
        assertEquals(2,r.all.count);assertEquals(1,r.all.wins);assertEquals(1,r.all.losses);
        assertEquals(a.cash-200,r.all.net,1e-8);assertEquals(2,r.manual.count);assertEquals(0,r.auto.count);
    }
    @Test public void exactNetGoalIncludesFundingAndFees(){
        for(boolean up:new boolean[]{true,false}){
            PaperLedger.Account a=new PaperLedger.Account();
            PaperSignal.Plan p=plan(up,PaperSignal.FUTURES);p.leverage=5;
            PaperLedger.Position pos=PaperLedger.open(a,p,q(p.market,100,NOW),10,0,"MANUAL",false,NOW);
            PaperMarket.Price tick=q(p.market,100,NOW+1);tick.settlements.put(NOW+1,.001);
            PaperLedger.mark(a,tick,NOW+1);PaperLedger.mark(a,tick,NOW+1);
            assertEquals(pos.direction()*pos.qty*.1,pos.funding,1e-8);
            assertEquals(0,PaperLedger.mark(a,q(p.market,pos.target-pos.direction()*.01,NOW+2),NOW+2));
            assertEquals(1,PaperLedger.mark(a,q(p.market,pos.target,NOW+3),NOW+3));
            assertEquals(201,a.cash,1e-8);
        }
    }
    @Test public void exchangeAndAppLimits(){
        PaperSignal.Plan p=plan(true,PaperSignal.FUTURES);p.leverage=6;assertFalse(p.eligible());
        p.leverage=5;PaperMarket.Price price=q(p.market,100,NOW);price.maxLev=4;
        assertThrows(IllegalArgumentException.class,()->PaperLedger.open(new PaperLedger.Account(),p,price,10,"MANUAL",NOW));
        assertEquals(604800000L,PaperSignal.period("1w"));
        assertEquals("BTC-SWAP-USDT",PaperMarket.contract("BTCUSDT"));
    }
}
