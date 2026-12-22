package com.mahlin.crypto;
import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.file.*;
import java.util.*;
import java.net.*;
import java.net.http.*;
import com.sun.net.httpserver.HttpServer;

public class ServerTest {
    @Test public void independentBots() throws Exception{
        Path dir=Files.createTempDirectory("dual");
        try(ServerStore store=new ServerStore(dir);ServerEngine e=new ServerEngine(store,fake())){
            e.configure("SPOT",5,10,0,false,false,2,true);
            e.configure("FUTURES",3,12,.5,false,true,8,true);
            e.spot.scan();e.futures.scan();
            var state=store.snapshot();
            assertTrue(state.spot.auto&&state.futures.auto);
            assertEquals(1,state.spot.autoLeverage);assertEquals(3,state.futures.autoLeverage);
            assertEquals(3,state.spot.scanned);assertEquals(3,state.futures.scanned);
            assertEquals(5,state.account.open.size());
            assertEquals(2,state.account.open.stream().filter(p->p.market.equals("FUTURES")).count());
            e.spot.stop();e.futures.scan();
            assertFalse(store.snapshot().spot.auto);assertTrue(store.snapshot().futures.auto);
            e.configure("SPOT",1,10,0,false,false,2,false);e.spot.scan();
            assertEquals(12,store.snapshot().spot.manualRemaining);assertEquals(6,store.snapshot().futures.scanned);
        }
        try(ServerStore store=new ServerStore(dir);ServerEngine e=new ServerEngine(store,fake())){
            assertTrue(store.snapshot().futures.auto);
            e.futures.stop();
            assertEquals(12,store.snapshot().spot.manualRemaining);
            assertEquals(5,store.snapshot().account.open.size());
        }
    }
    @Test public void v3Position()throws Exception{
        try(ServerStore store=new ServerStore(Files.createTempDirectory("position"));ServerEngine engine=new ServerEngine(store,fake())){
            var plan=fake().plan("BTCUSDT","SPOT",1);
            var quote=fake().quote("BTCUSDT","SPOT");
            var pos=store.transact(s->PaperLedger.open(s.account,plan,quote,10,0,"TEST",false,System.currentTimeMillis()));
            assertEquals(105,pos.target,0);
            engine.manage(pos.id,25,pos.qty);
            try{engine.manage(pos.id,25,pos.qty);fail();}catch(IllegalArgumentException expected){}
            var a=store.snapshot().account;
            assertEquals(pos.qty*.75,a.open.get(0).qty,1e-10);
            long now=System.currentTimeMillis();
            assertTrue(PaperLedger.moveBreakEven(a,pos.id,new PaperMarket.Price("BTCUSDT","SPOT",103,now),now));
            assertEquals(1,PaperLedger.mark(a,new PaperMarket.Price("BTCUSDT","SPOT",105,now+1),now+1));
            assertTrue(a.open.isEmpty());
        }
    }
    @Test public void migration()throws Exception{
        Path dir=Files.createTempDirectory("legacy");
        var s=new ServerStore.State();s.account.cash=174;s.account.auto=true;
        String old=ServerStore.JSON.toJson(s);Files.writeString(dir.resolve("ledger.json"),old);
        try(ServerStore store=new ServerStore(dir)){
            assertEquals(174,store.snapshot().account.cash,0);
            assertFalse(store.snapshot().spot.auto);assertEquals(0,store.snapshot().spot.manualRemaining);
            try(var files=Files.list(dir.resolve("backups"))){
                assertEquals(old,Files.readString(files.filter(p->p.getFileName().toString().startsWith("before-v3")).findFirst().get()));
            }
        }
        assertEquals("BTC-SWAP-USDT",SpotScan.instrument("BTCUSDT","FUTURES"));
        assertEquals("BTCUSDT",SpotScan.instrument("BTCUSDT","SPOT"));
    }
    @Test public void repeatedScanPreservesProgress() throws Exception{
        try(ServerStore store=new ServerStore(Files.createTempDirectory("scan"));ServerEngine engine=new ServerEngine(store,fake())){
            engine.configure("SPOT",1,10,.5,false,false,2,false);engine.spot.scan();
            try{engine.configure("SPOT",1,10,.5,false,false,2,false);fail();}catch(IllegalArgumentException ok){}
            assertEquals(3,store.snapshot().spot.scanned);
            for(int i=0;i<4;i++)engine.spot.scan();
            assertEquals(15,store.snapshot().spot.scanned);assertEquals(0,store.snapshot().spot.manualRemaining);
            assertTrue(store.snapshot().account.open.isEmpty());
            assertEquals(2,store.snapshot().spot.durationHours);
        }
    }
    @Test public void manualAndSettings() throws Exception {
        Path dir=Files.createTempDirectory("desk");
        try(ServerStore store=new ServerStore(dir);ServerEngine engine=new ServerEngine(store,fake())){
            var input=new com.google.gson.JsonObject();
            input.addProperty("symbol","BTCUSDT");input.addProperty("market","SPOT");input.addProperty("leverage",1);
            input.addProperty("add",false);engine.desk.settings(input);
            assertFalse(store.snapshot().watch.contains("BTCUSDT"));
            input.addProperty("add",true);engine.desk.settings(input);
            input.addProperty("signal","stale");input.addProperty("expectedLev",1);
            try{engine.desk.manual(input,true);fail();}catch(IllegalArgumentException ok){}
            assertTrue(store.snapshot().account.open.isEmpty());
            assertFalse(store.snapshot().spot.auto);
            assertEquals(0,PaperReport.analyze(store.snapshot().account,System.currentTimeMillis()).all.count);
        }
        try(ServerStore store=new ServerStore(dir)){assertTrue(store.snapshot().watch.contains("BTCUSDT"));}
    }
    @Test public void networkDiagnosticsDoNotLeakDetails(){
        assertEquals("HTTP 403",ServerEngine.diagnostic(new java.io.IOException("private",new Market.HttpError(403))));
        assertEquals("DNS lookup failed",ServerEngine.diagnostic(new java.net.UnknownHostException("sensitive")));
        assertEquals("TLS handshake/certificate",ServerEngine.diagnostic(new javax.net.ssl.SSLHandshakeException("private")));
        assertEquals("Ledger write failed",ServerEngine.diagnostic(new java.io.UncheckedIOException(new java.io.IOException("private"))));
    }
    @Test public void ledgerPersistsAndRejectsSecondProcess() throws Exception{
        Path p=Files.createTempDirectory("mahlin-test");
        try(ServerStore store=new ServerStore(p)){
            assertEquals(200,store.snapshot().account.cash,0);
            store.transact(s->{s.account.cash=199;return null;});
            try{new ServerStore(p);fail("duplicate");}catch(java.io.IOException expected){}
            try{store.transact(s->{s.account.cash=-1;return null;});fail();}catch(java.io.UncheckedIOException expected){}
            assertEquals(199,store.snapshot().account.cash,0);
        }
        try(ServerStore store=new ServerStore(p)){assertEquals(199,store.snapshot().account.cash,0);}
    }
    @Test public void corruptLedgerDoesNotReset() throws Exception{
        Path p=Files.createTempDirectory("mahlin-bad");Files.writeString(p.resolve("ledger.json"),"{ broken");
        try{new ServerStore(p);fail();}catch(java.io.IOException expected){}
        assertEquals("{ broken",Files.readString(p.resolve("ledger.json")));
    }
    static ServerEngine.Feed fake(){return new ServerEngine.Feed(){
        public List<String> universe(){return List.of("BTCUSDT","ETHUSDT","SOLUSDT");}
        public Indicators.Candle week(String x){return new Indicators.Candle(101,102,99,100,200,System.currentTimeMillis()-1);}
        public PaperSignal.Plan plan(String x,String m,int l){
            PaperSignal.Plan p=new PaperSignal.Plan();p.symbol=x;p.market=m;p.side="LONG";p.frame="1h";p.candleTime=System.currentTimeMillis()-1;p.expires=p.candleTime+3600000;p.entry=100;p.low=99;p.high=101;p.stop=98;p.target=105;p.atr=1.25;p.leverage=1;p.reason="synthetic";p.rank=50;return p;
        }
        public PaperMarket.Price quote(String s,String m){return new PaperMarket.Price(s,m,100,System.currentTimeMillis());}
    };}
    @Test public void scanDoesNotTradeAndStopDisarms() throws Exception{
        try(ServerStore store=new ServerStore(Files.createTempDirectory("mahlin-engine"));ServerEngine engine=new ServerEngine(store,fake())){
            engine.configure("SPOT",1,10,0,false,false,8,false);engine.spot.scan();
            assertEquals(3,store.snapshot().spot.opportunities.size());assertEquals(0,store.snapshot().account.open.size());
            engine.spot.stop();engine.configure("SPOT",1,10,0,false,false,8,true);engine.spot.scan();
            assertEquals(3,store.snapshot().account.open.size());
            engine.spot.stop();assertFalse(store.snapshot().spot.auto);engine.spot.scan();
            assertEquals(3,store.snapshot().account.open.size());
        }
    }
    @Test public void authenticatedHttpAndCsrf() throws Exception{
        try(ServerStore store=new ServerStore(Files.createTempDirectory("mahlin-http"));ServerEngine engine=new ServerEngine(store,fake())){
            ServerMain main=new ServerMain(store,engine,"localTestOnly");
            HttpServer http=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            main.register(http);http.start();
            try{
                URI url=URI.create("http://127.0.0.1:"+http.getAddress().getPort()+"/api/state");
                HttpClient c=HttpClient.newHttpClient();String auth="Basic "+Base64.getEncoder().encodeToString("mahlin:localTestOnly".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                assertEquals(401,c.send(HttpRequest.newBuilder(url).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
                assertEquals(200,c.send(HttpRequest.newBuilder(url).header("Authorization",auth).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
                URI stop=url.resolve("/api/stop");
                assertEquals(403,c.send(HttpRequest.newBuilder(stop).header("Authorization",auth).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
                assertEquals(200,c.send(HttpRequest.newBuilder(stop).header("Authorization",auth).header("Content-Type","application/json").header("X-Mahlin-Action","1").POST(HttpRequest.BodyPublishers.ofString("{\"market\":\"SPOT\"}")).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
            }finally{http.stop(0);}
        }
    }
    @Test public void additionalIndicatorsFlatAndTrending(){
        List<Indicators.Candle> flat=new ArrayList<>(),up=new ArrayList<>();
        for(int i=0;i<60;i++){flat.add(new Indicators.Candle(100,100,100,100,10,i+1));double q=100+i;up.add(new Indicators.Candle(q,q+1,q-1,q,10,i+1));}
        ExtraIndicators.Values f=ExtraIndicators.calculate(Indicators.calculate(flat)),u=ExtraIndicators.calculate(Indicators.calculate(up));
        assertEquals(0,f.adx,1e-8);assertEquals(100,f.vwap20,1e-8);assertEquals(0,f.obvDelta20,1e-8);
        assertTrue(Double.isNaN(f.stochRsi));assertEquals(100,u.adx,1e-8);assertEquals(149.5,u.vwap20,1e-8);assertEquals(200,u.obvDelta20,1e-8);
    }
}

