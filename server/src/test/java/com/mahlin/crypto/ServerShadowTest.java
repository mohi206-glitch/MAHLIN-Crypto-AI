package com.mahlin.crypto;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import com.sun.net.httpserver.HttpServer;

public class ServerShadowTest {
    static final String SP="SPOT",FU="FUTURES",BTC="BTCUSDT";
    static long now(){return System.currentTimeMillis();}
    static List<Indicators.Candle> bars(int n,long last,boolean flat){
        ArrayList<Indicators.Candle> b=new ArrayList<>();
        for(int i=0;i<n;i++){double px=flat?100:100-(n-1-i)*.08;b.add(new Indicators.Candle(px,px+.2,px-.2,px,100,last-(n-1-i)*3600000L));}return b;
    }
    static Indicators.Result technical(long last){
        var r=Indicators.calculate(bars(251,last,false));
        r.close=100;r.atr=1;r.rsi=55;r.volumeRatio=1.2;r.ema20=99;r.ema50=98;r.macd=1;r.signal=0;r.risk=0;r.breakDown=false;return r;
    }
    static ServerIndicators.Context context(long last,String regime){
        var r=technical(last);return new ServerIndicators.Context(r,ServerIndicators.at(r.candles,r.candles.length-1),30,regime,1,1,1,1,0,0);
    }
    static PaperSignal.Plan plan(String symbol,String market,String frame,long time){
        var p=new PaperSignal.Plan();p.symbol=symbol;p.market=market;p.frame=frame;p.side="LONG";p.reason="fixture";p.candleTime=time;p.expires=time+PaperSignal.period(frame)+60000;p.entry=100;p.low=99.5;p.high=100.5;p.stop=98;p.target=105;p.atr=1.25;p.leverage=1;return p;
    }
    static PaperMarket.Price q(String market,String symbol,double px,long t){return new PaperMarket.Price(symbol,market,px,t);}
    static void reject(Runnable r){try{r.run();fail("Accepted invalid request");}catch(IllegalArgumentException|IllegalStateException expected){}}
    static void qualified(ServerShadow.Profile p,String regime,long before){
        for(int i=0;i<24;i++)p.trades.add(new ServerShadow.Trade(ServerShadow.SYMBOLS[i%3],regime,"I",before-1000+i,i%4==0?-.2:.4,i%4==0?-.25:.35,false));
    }
    @Test public void ichimokuDisplacedAndCausal(){
        var x=new ArrayList<Indicators.Candle>();for(int i=0;i<125;i++){double p=100+i;x.add(new Indicators.Candle(p,p+1,p-1,p,10,1+i));}
        var b=x.toArray(new Indicators.Candle[0]);var v=ServerIndicators.at(b,100);
        assertEquals(196,v.tenkan(),1e-10);assertEquals(187.5,v.kijun(),1e-10);assertEquals(165.75,v.spanA(),1e-10);assertEquals(148.5,v.spanB(),1e-10);
        assertEquals(v,ServerIndicators.at(Arrays.copyOf(b,101),100));assertTrue(Double.isNaN(ServerIndicators.at(b,76).spanB()));
    }
    @Test public void stochasticFlatAndWarmup(){
        var b=bars(90,now(),true).toArray(new Indicators.Candle[0]);
        // Flat close inside constant high/low gives 50; zero-range bars also give 50.
        assertEquals(50,ServerIndicators.at(b,89).slowK(),1e-10);assertEquals(50,ServerIndicators.at(b,89).slowD(),1e-10);
        var flat=new Indicators.Candle[90];for(int i=0;i<90;i++)flat[i]=new Indicators.Candle(100,100,100,100,1,i+1);
        assertEquals(50,ServerIndicators.at(flat,89).slowD(),1e-10);assertTrue(Double.isNaN(ServerIndicators.at(flat,16).slowD()));
    }
    @Test public void calculationDoesNotUseFuture(){
        var rows=bars(280,now(),false);var a=ServerIndicators.context(Indicators.calculate(rows.subList(0,251)));
        var b=ServerIndicators.context(Indicators.calculate(new ArrayList<>(rows.subList(0,251))));
        assertEquals(a.values(),b.values());assertEquals(a.ich(),b.ich());assertEquals(a.stoch(),b.stoch());
    }
    @Test public void analysisApiIncludesCloudAndOscillator(){
        var r=technical(now()-1000);Map<String,Object> m=ServerAnalysis.values(r);
        for(String k:List.of("tenkan","kijun","spanA","spanB","slowK","slowD","regime","directions"))assertTrue(m.get(k)!=null);
        var bars=(List<?>)m.get("bars");var last=(Map<?,?>)bars.get(bars.size()-1);
        assertEquals(m.get("spanB"),last.get("spanB"));assertEquals(m.get("slowK"),last.get("slowK"));
    }
    @Test public void noShortSpotAndVolatilityGate(){
        var c=context(now()-1000,ServerIndicators.DOWN);
        var shortCtx=new ServerIndicators.Context(c.r(),c.values(),30,ServerIndicators.DOWN,-1,-1,-1,-1,0,0);
        assertFalse(ServerIndicators.plan(BTC,SP,"1h",shortCtx,"ALL").eligible());
        assertEquals("SHORT",ServerIndicators.plan(BTC,FU,"1h",shortCtx,"ALL").side);
        c.r().atr=10;assertFalse(ServerIndicators.plan(BTC,FU,"1h",shortCtx,"ALL").eligible());
    }
    @Test public void rankingRequiresTwentyTradesAndThreeSymbols(){
        long t=now();var p=new ServerShadow.Profile();
        for(int i=0;i<19;i++)p.trades.add(new ServerShadow.Trade(ServerShadow.SYMBOLS[i%3],ServerIndicators.UP,"I",t-1000+i,1,.8,false));
        assertFalse(ServerShadow.score(p,ServerIndicators.UP,t).qualified());
        p.trades.add(new ServerShadow.Trade(BTC,ServerIndicators.UP,"I",t-100,1,.8,false));
        assertTrue(ServerShadow.score(p,ServerIndicators.UP,t).qualified());
        for(var e:p.trades)e.symbol=BTC;assertFalse(ServerShadow.score(p,ServerIndicators.UP,t).qualified());
    }
    @Test public void rankingRejectsFutureRegimeAndUncertainty(){
        long t=now();var p=new ServerShadow.Profile();qualified(p,ServerIndicators.UP,t);
        assertTrue(ServerShadow.score(p,ServerIndicators.UP,t).qualified());
        assertFalse(ServerShadow.score(p,ServerIndicators.DOWN,t).qualified());
        assertFalse(ServerShadow.score(p,ServerIndicators.UP,t-2000).qualified());
        p.trades.get(0).uncertain=true;assertFalse(ServerShadow.score(p,ServerIndicators.UP,t).qualified());
    }
    @Test public void rankingRejectsCostsAndDrawdown(){
        long t=now();var p=new ServerShadow.Profile();qualified(p,ServerIndicators.UP,t);
        for(var e:p.trades)e.stress=-.1;assertFalse(ServerShadow.score(p,ServerIndicators.UP,t).qualified());
        qualified(p,ServerIndicators.UP,t);p.trades.get(0).stress=-10;assertFalse(ServerShadow.score(p,ServerIndicators.UP,t).qualified());
    }
    @Test public void adaptiveSelectsOnlySameFrameAndRegime(){
        long t=now();var m=new ServerShadow.LabMarket(FU);
        qualified(m.profiles.get("IS_4H"),ServerIndicators.UP,t);
        qualified(m.profiles.get("I_1H"),ServerIndicators.UP,t);
        var plans=Map.of("IS_4H",plan(BTC,FU,"4h",t-1000),"I_1H",plan(BTC,FU,"1h",t-1000));
        assertEquals("I_1H",ServerShadow.choose(m,FU,"1h",ServerIndicators.UP,t,plans).id());
        assertEquals("IS_4H",ServerShadow.choose(m,FU,"4h",ServerIndicators.UP,t,plans).id());
        assertTrue(ServerShadow.choose(m,FU,"1h",ServerIndicators.RANGE,t,plans)==null);
        assertTrue(ServerShadow.choose(m,FU,"1h",ServerIndicators.VOLATILE,t,plans)==null);
    }
    @Test public void adaptiveWaitsWithoutHistory(){
        long t=now();var m=new ServerShadow.LabMarket(SP);var c=context(t-1000,ServerIndicators.UP);
        ServerShadow.evaluate(m,SP,BTC,"1h",c,Map.of("I_1H",plan(BTC,SP,"1h",c.r().time)),q(SP,BTC,100,t),t);
        assertTrue(m.profiles.get("ADAPTIVE_1H").account.open.isEmpty());assertEquals("WAIT",m.profiles.get("ADAPTIVE_1H").chosen);
        assertEquals(1,m.profiles.get("I_1H").entries);
    }
    @Test public void adaptiveIsolatedWalletAndNoDuplicateCandle(){
        long t=now();var m=new ServerShadow.LabMarket(SP);var c=context(t-1000,ServerIndicators.UP);
        qualified(m.profiles.get("I_1H"),ServerIndicators.UP,t);
        var plans=Map.of("I_1H",plan(BTC,SP,"1h",c.r().time));
        ServerShadow.evaluate(m,SP,BTC,"1h",c,plans,q(SP,BTC,100,t),t);
        var i=m.profiles.get("I_1H");var a=m.profiles.get("ADAPTIVE_1H");
        assertEquals(1,a.entries);assertTrue(i.account!=a.account);assertEquals("I_1H",a.chosen);assertEquals(100,m.profiles.get("B_1H").account.free(SP),1e-9);
        ServerShadow.evaluate(m,SP,BTC,"1h",c,plans,q(SP,BTC,100,t),t);
        assertEquals(1,a.entries);assertEquals(1,i.entries);assertEquals(1,a.account.open.size());
    }
    @Test public void partialExitsAggregateOnceAndCostStress(){
        long t=now();var m=new ServerShadow.LabMarket(SP);var c=context(t-1000,ServerIndicators.UP);
        ServerShadow.evaluate(m,SP,BTC,"1h",c,Map.of("I_1H",plan(BTC,SP,"1h",c.r().time)),q(SP,BTC,100,t),t);
        var p=m.profiles.get("I_1H");ServerShadow.mark(m,SP,BTC,q(SP,BTC,103,t+1000),t+1000);
        assertEquals(0,p.trades.size());assertEquals(1,p.pending.size());assertEquals(1,p.account.open.size());
        ServerShadow.mark(m,SP,BTC,q(SP,BTC,106,t+2000),t+2000);
        assertEquals(1,p.trades.size());assertEquals(0,p.pending.size());assertEquals(0,p.account.open.size());
        assertEquals(p.account.walletEquity(SP)-100,p.trades.get(0).net,1e-8);assertTrue(p.trades.get(0).stress<p.trades.get(0).net);
        ServerShadow.mark(m,SP,BTC,q(SP,BTC,106,t+3000),t+3000);assertEquals(1,p.trades.size());
    }
    @Test public void badQuoteBlocksEntryAndMarksUncertain(){
        long t=now();var m=new ServerShadow.LabMarket(SP);var c=context(t-1000,ServerIndicators.UP);
        var plans=Map.of("I_1H",plan(BTC,SP,"1h",c.r().time));
        ServerShadow.evaluate(m,SP,BTC,"1h",c,plans,q(FU,BTC,100,t),t);assertEquals(0,m.profiles.get("I_1H").entries);
        m.candles.clear();ServerShadow.evaluate(m,SP,BTC,"1h",c,plans,q(SP,BTC,100,t),t);
        var p=m.profiles.get("I_1H");ServerShadow.mark(m,SP,BTC,null,t+1000);assertTrue(p.account.open.get(0).quoteFailed);
        ServerShadow.mark(m,SP,BTC,q(SP,BTC,106,t+2000),t+2000);assertTrue(p.trades.get(0).uncertain);
    }
    static class Fake implements ServerEngine.Feed {
        volatile boolean failQuote;volatile CountDownLatch arrived,release;volatile long last=now()-1000;volatile double price=100;
        public List<String> universe(){return List.of(ServerShadow.SYMBOLS);}
        public PaperSignal.Plan plan(String symbol,String market,int lev){return ServerShadowTest.plan(symbol,market,"1h",last);}
        public PaperMarket.Price quote(String symbol,String market)throws Exception{if(failQuote)throw new java.io.IOException("offline");return q(market,symbol,price,now());}
        public Indicators.Result technical(String symbol,String market,String frame)throws Exception{if(arrived!=null){arrived.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new IllegalStateException("test timeout");}return ServerShadowTest.technical(last);}
    }
    @Test public void noActiveBalanceMutationAndRestartPreservesTrades()throws Exception{
        Path dir=Files.createTempDirectory("shadow");Fake f=new Fake();
        try(var store=new ServerStore(dir);var e=new ServerEngine(store,f)){
            String active=ServerStore.JSON.toJson(store.snapshot().account);
            e.shadow.configure(SP,true);e.shadow.tick(SP);
            assertTrue(e.shadow.snapshot().spot.profiles.get("BASE_1H").entries>0);
            assertEquals(active,ServerStore.JSON.toJson(store.snapshot().account));assertFalse(e.shadow.snapshot().futures.enabled);
            assertTrue(Files.exists(dir.resolve("shadow-3.2.json")));
        }
        try(var store=new ServerStore(dir);var e=new ServerEngine(store,f)){
            var s=e.shadow.snapshot();assertFalse(s.spot.enabled);assertTrue(s.spot.profiles.get("BASE_1H").account.open.size()>0);
            assertEquals(200,store.snapshot().account.cash,0);
            f.price=110;for(int i=0;i<3;i++)e.shadow.tick(SP);
            assertEquals(1,e.shadow.snapshot().spot.profiles.get("BASE_1H").closed);
        }
    }
    @Test public void stopWhileAnalysisInFlightPreventsLateEntry()throws Exception{
        Path dir=Files.createTempDirectory("shadow-stop");Fake f=new Fake();f.arrived=new CountDownLatch(1);f.release=new CountDownLatch(1);
        try(var store=new ServerStore(dir);var e=new ServerEngine(store,f)){
            e.shadow.configure(SP,true);
            var task=CompletableFuture.runAsync(()->{try{e.shadow.tick(SP);}catch(Exception ex){throw new CompletionException(ex);}});
            assertTrue(f.arrived.await(3,TimeUnit.SECONDS));e.shadow.configure(SP,false);f.release.countDown();task.get(5,TimeUnit.SECONDS);
            assertTrue(e.shadow.snapshot().spot.profiles.values().stream().allMatch(p->p.entries==0));
        }
    }
    @Test public void emergencyPausesBothAndResumeDoesNotRearm()throws Exception{
        try(var store=new ServerStore(Files.createTempDirectory("shadow-emergency"));var e=new ServerEngine(store,new Fake())){
            e.shadow.configure(SP,true);e.shadow.configure(FU,true);e.emergency(true);
            assertFalse(e.shadow.snapshot().spot.enabled);assertFalse(e.shadow.snapshot().futures.enabled);
            reject(()->e.shadow.configure(SP,true));e.emergency(false);assertFalse(e.shadow.snapshot().spot.enabled);
        }
    }
    @Test public void corruptShadowNeverResetsActiveOrOverwrites()throws Exception{
        Path dir=Files.createTempDirectory("shadow-corrupt");Path file=dir.resolve("shadow-3.2.json");Files.writeString(file,"{bad");
        try(var store=new ServerStore(dir);var e=new ServerEngine(store,new Fake())){
            assertFalse((Boolean)e.shadow.status(now()).get("available"));reject(()->e.shadow.configure(SP,true));
            assertEquals("{bad",Files.readString(file));assertEquals(200,store.snapshot().account.cash,0);
        }
    }
    @Test public void shadowEndpointsAuthenticatedAndCsrfProtected()throws Exception{
        try(var store=new ServerStore(Files.createTempDirectory("shadow-http"));var e=new ServerEngine(store,new Fake())){
            var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);new ServerMain(store,e,"local").register(server);server.start();
            try{
                URI u=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/api/shadow");HttpClient c=HttpClient.newHttpClient();
                assertEquals(401,c.send(HttpRequest.newBuilder(u).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
                String auth="Basic "+Base64.getEncoder().encodeToString("mahlin:local".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var get=c.send(HttpRequest.newBuilder(u).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,get.statusCode());assertTrue(get.body().contains("ADAPTIVE_1H"));
                String body="{\"market\":\"SPOT\",\"enabled\":true}";
                assertEquals(403,c.send(HttpRequest.newBuilder(u).header("Authorization",auth).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
                assertEquals(200,c.send(HttpRequest.newBuilder(u).header("Authorization",auth).header("Content-Type","application/json").header("X-Mahlin-Action","1").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
                assertTrue(e.shadow.snapshot().spot.enabled);
                assertEquals(200,store.snapshot().account.cash,0);
            }finally{server.stop(0);}
        }
    }
}
