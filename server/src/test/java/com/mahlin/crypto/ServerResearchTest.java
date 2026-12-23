package com.mahlin.crypto;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.mahlin.crypto.ServerResearch.*;
import java.util.*;
import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import com.sun.net.httpserver.HttpServer;
import org.json.*;

public class ServerResearchTest {
    static long BASE=1800000000000L/FOUR*FOUR;
    static Bar[] bars(int size,long step,double slope){
        Bar[] b=new Bar[size];for(int i=0;i<size;i++){double px=100+i*slope;b[i]=new Bar(BASE+(i+1)*step-1,px,px+1,px-1,px+.1,1000,100000);}return b;
    }
    static void reject(Runnable r){try{r.run();fail("Accepted invalid input");}catch(IllegalArgumentException|IllegalStateException expected){}}
    static Feature fixture(String regime,int dir,int[] signal,double volume,double turnover) {
        return new Feature(1000,100,2,volume,turnover,.4,dir,dir,.5,1,dir,dir,regime,signal,signal,signal,95,105);
    }
    static Config config(String family,double prob){return new Config(family,0,.85,1.8,2.5,true,prob);}
    @Test public void aggregateOnlyCompleteAndAligned(){
        Bar[] b=bars(129,STEP,.1);Bar[] h=aggregate(b,4);assertEquals(32,h.length);
        assertEquals(b[3].time(),h[0].time());assertEquals(b[0].open(),h[0].open(),0);assertEquals(b[3].close(),h[0].close(),0);assertEquals(400000,h[0].quote(),0);
    }
    @Test public void gapsAndInvalidOHLCRejected(){
        Bar[] b=bars(80,STEP,.1);b[25]=b[26];reject(()->validate(b,STEP));
        reject(()->new Bar(BASE,100,99,90,100,1,1));
        reject(()->new Bar(BASE,100,110,90,100,1,Double.NaN));
    }
    @Test public void closedHigherFramesAndCausality(){
        Bar[] b=bars(1280,STEP,.02),h=aggregate(b,4),f=aggregate(b,16);int i=1200,j=at(h,b[i].time()),k=at(f,b[i].time());
        Feature a=feature(b,i,h,j,f,k);
        assertTrue(a!=null);assertTrue(a.time()==b[i].time());
        Feature r=feature(Arrays.copyOf(b,i+1),i,Arrays.copyOf(h,j+1),j,Arrays.copyOf(f,k+1),k);
        assertEquals(a.atr(),r.atr(),0);assertEquals(a.regime(),r.regime());assertTrue(Arrays.equals(a.breakout(),r.breakout()));
        reject(()->feature(b,i,h,j+1,f,k));reject(()->feature(b,i,h,j,f,k+1));
    }
    @Test public void warmupAndLookup(){
        Bar[] b=bars(1280,STEP,.02),h=aggregate(b,4),f=aggregate(b,16);assertTrue(feature(b,12,h,2,f,0)==null);
        assertEquals(-1,at(h,BASE));assertEquals(0,at(h,h[0].time()));assertEquals(0,at(h,h[1].time()-1));
    }
    @Test public void directionVolumeRegimeAndSpotGate(){
        var x=fixture("UP",1,new int[]{1,1,1},1.5,100000);assertEquals(1,direction(x,config("BREAKOUT",0),false,0));
        assertEquals(0,direction(x,config("SWEEP",0),true,1));
        assertEquals(0,direction(fixture("DOWN",-1,new int[]{-1,-1,-1},1.5,100000),config("PULLBACK",0),false,1));
        assertEquals(-1,direction(fixture("DOWN",-1,new int[]{-1,-1,-1},1.5,100000),config("PULLBACK",0),true,1));
        assertEquals(0,direction(fixture("UP",1,new int[]{1,1,1},.4,100000),config("BREAKOUT",0),true,1));
        assertEquals(0,direction(fixture("UP",1,new int[]{1,1,1},1.5,100),config("BREAKOUT",0),true,1));
        assertEquals(0,direction(fixture("VOLATILE",1,new int[]{1,1,1},1.5,100000),config("BREAKOUT",0),true,1));
        assertEquals(0,direction(fixture("TRANSITION",1,new int[]{1,1,1},1.5,100000),config("BREAKOUT",0),true,1));
    }
    @Test public void probabilityGateFailsClosed(){
        var x=fixture("UP",1,new int[]{1,1,1},1.5,100000);
        assertEquals(0,direction(x,config("BREAKOUT",.55),true,.54));assertEquals(0,direction(x,config("BREAKOUT",.55),true,Double.NaN));
        assertEquals(1,direction(x,config("BREAKOUT",.55),true,.56));assertTrue(Double.isNaN(probability(x,1,new double[1])));
    }
    @Test public void stressedRiskSizingAndGap(){
        var x=fixture("UP",1,new int[]{1,1,1},1.5,100000);Config c=config("BREAKOUT",0);
        Plan p=plan(x,c,1,100,100,100,0,.5);assertTrue(p!=null);assertTrue(p.notional()<=25);assertTrue(p.risk()<=.5+1e-10);
        assertTrue(plan(x,c,1,102,100,100,0,.5)==null);
        assertTrue(plan(x,c,1,100,100,5,0,.5)==null);assertTrue(plan(x,c,1,100,100,100,1.5,.5)==null);
    }
    @Test public void trailNeverLoosens(){
        assertEquals(95,trail(95,1,96,2),0);assertEquals(101,trail(95,1,104,2),0);
        assertEquals(105,trail(105,-1,104,2),0);assertEquals(99,trail(105,-1,96,2),0);
    }
    @Test public void targetLabelsCannotCrossTrainingBoundary(){
        Bar[] b=bars(80,STEP,.1);var f=fixture("UP",1,new int[]{1,1,1},1.5,100000);
        assertEquals(-1,label(b,5,f,1,37));assertEquals(-1,label(b,60,f,1,80));
    }
    @Test public void logisticLearnsAndRejectsTooFew(){
        List<double[]> x=new ArrayList<>();List<Integer> y=new ArrayList<>();
        for(int i=0;i<600;i++){double[] a=new double[10];a[0]=1;a[1]=i%2==0?1:-1;x.add(a);y.add(i%2==0?1:0);}
        assertTrue(train(x.subList(0,30),y.subList(0,30))==null);double[] w=train(x,y);assertTrue(w!=null&&w[1]>0);
        assertTrue(w.length==10);
    }
    @Test public void qualificationRequiresAllThresholds(){
        assertFalse(qualifies(299,2,1,2,5,2));assertFalse(qualifies(300,2,-1,2,5,2));assertFalse(qualifies(300,2,1,1.49,5,2));assertFalse(qualifies(300,2,1,2,11,2));assertFalse(qualifies(300,2,1,2,5,1));assertTrue(qualifies(300,2,1,2,5,2));
    }
    @Test public void gridDistinctAndComplete(){
        assertEquals(972,grid().size());assertEquals(972,new HashSet<>(grid()).size());
    }
    @Test public void fundingAndStressAreAdverse(){
        var p=new ServerResearchAudit.Position(new Plan(1,100,98,105,20,.5,.5),0,1000,"UP");
        assertTrue(p.pnl(105,1000+FOUR,true,true)<p.pnl(105,1000+FOUR,true,false));
        assertTrue(p.pnl(105,1000+FOUR,true,false)<p.pnl(105,1000+FOUR,false,false));
        assertTrue(p.pnl(105,1000+3*FOUR,true,true)<p.pnl(105,1000+FOUR,true,true));
    }
    @Test public void portfolioAccountingAndAmbiguousStopFirst(){
        Bar[] bars=bars(80,STEP,0);Feature[] f=new Feature[80];Arrays.fill(f,fixture("UP",1,new int[]{1,1,1},1.5,100000));
        double[] prob=new double[80];Arrays.fill(prob,.9);
        bars[70]=new Bar(bars[70].time(),100,112,90,100,1000,100000);
        var s=new ServerResearchAudit.Series("BTCUSDT",bars,f,prob,prob);
        var r=ServerResearchAudit.replay(new ServerResearchAudit.Series[]{s},70,71,config("BREAKOUT",0),false,"TEST");
        assertEquals(1,r.trades);assertTrue(r.stress<0);assertEquals(100+r.stress,r.endingEquity,1e-8);
    }
    @Test public void closedParserRejectsStaleAndDuplicate(){
        JSONArray a=new JSONArray();long now=BASE+81*STEP;
        for(int i=0;i<81;i++)a.put(new JSONArray(List.of(BASE+i*STEP,100,101,99,100,100,0,100000)));
        a.put(new JSONArray(List.of(now,100,101,99,100,100,0,100000)));
        assertEquals(81,ServerResearchPanel.parse(a,STEP,now).length);
        reject(()->ServerResearchPanel.parse(a,STEP,now+STEP*3));
        a.put(a.getJSONArray(0));reject(()->ServerResearchPanel.parse(a,STEP,now));
    }
    @Test public void frozenModelDiagnosticsCannotExecute()throws Exception{
        var report=ServerResearchPanel.load();assertTrue(report.has("selected"));
        long now=BASE+1280*STEP;Bar[] arr=bars(1280,STEP,.02);
        var panel=new ServerResearchPanel((s,m,frame,t)->frame.equals("15m")?arr:frame.equals("1h")?aggregate(arr,4):aggregate(arr,16),report);
        Map<String,Object> r=panel.analyze("BTCUSDT","SPOT",now);
        assertEquals("WAIT",r.get("action"));assertEquals(Boolean.FALSE,r.get("executionEnabled"));assertTrue(r.containsKey("longProbability"));
    }
    @Test public void authenticatedReadOnlyResearchRoute()throws Exception{
        try(var store=new ServerStore(Files.createTempDirectory("research-http"));var e=new ServerEngine(store,new ServerShadowTest.Fake())){
            var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);new ServerMain(store,e,"local").register(server);server.start();
            try{
                URI u=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/api/research");HttpClient c=HttpClient.newHttpClient();
                assertEquals(401,c.send(HttpRequest.newBuilder(u).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
                String auth="Basic "+Base64.getEncoder().encodeToString("mahlin:local".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var get=c.send(HttpRequest.newBuilder(u).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,get.statusCode());assertTrue(get.body().contains("\"executionEnabled\":false"));
                assertEquals(404,c.send(HttpRequest.newBuilder(u).header("Authorization",auth).header("Content-Type","application/json").header("X-Mahlin-Action","1").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
                assertEquals(200,store.snapshot().account.cash,0);
            }finally{server.stop(0);}
        }
    }
}
