package com.mahlin.crypto;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ServerMain {
    private final long started=System.currentTimeMillis();
    private final ServerResearchPanel research=new ServerResearchPanel();
    private final ServerStore store;
    private final ServerEngine engine;
    private final byte[] credentials;
    private long window;
    private int failures;
    synchronized boolean limited(long now){
        if(now-window>=30000||now<window){window=now;failures=0;}
        return ++failures>8;
    }
    private final byte[] page;
    private final AtomicBoolean analysisBusy=new AtomicBoolean();
    private final Map<String,Cached> cache=new HashMap<>();
    record Cached(long at,Map<String,Object> data){}
    ServerMain(ServerStore s,ServerEngine e,String password) throws IOException {
        store=s;engine=e;credentials=("Basic "+Base64.getEncoder().encodeToString(("mahlin:"+password).getBytes(StandardCharsets.UTF_8))).getBytes(StandardCharsets.UTF_8);
        try(InputStream in=ServerMain.class.getResourceAsStream("/dashboard.html")){if(in==null)throw new IOException("Dashboard missing");page=in.readAllBytes();}
    }
    static String password(Path dir) throws IOException {
        if("1".equals(System.getenv("MAHLIN_SERVICE"))){
            String secret=System.getenv("MAHLIN_DASHBOARD_SECRET");
            if(secret==null||!secret.matches("[A-Za-z0-9_-]{43}"))throw new IOException("Service credential unavailable");
            return secret;
        }
        Path p=dir.resolve("dashboard-password.txt");
        if(Files.exists(p)){
            String secret=Files.readString(p).strip();
            if(!secret.matches("[A-Za-z0-9_-]{43}"))throw new IOException("Invalid dashboard password file");
            return secret;
        }
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);
        String secret=Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        Files.writeString(p,secret,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
        try{Files.setPosixFilePermissions(p,java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));}catch(UnsupportedOperationException ignored){}
        return secret;
    }
    static Path dataDirectory(){
        String explicit=System.getenv("MAHLIN_DATA_DIR");
        if(explicit!=null&&!explicit.isBlank())return Path.of(explicit);
        String local=System.getenv("LOCALAPPDATA");
        return local!=null?Path.of(local,"MAHLIN","Server"):Path.of(System.getProperty("user.home"),".mahlin-server");
    }
    public static void main(String[] args) throws Exception {
        KeyPairGenerator.getInstance("EC");
        Path dir=dataDirectory();
        ServerStore store=new ServerStore(dir);
        ServerEngine engine=new ServerEngine(store,new ServerEngine.Live());
        HttpServer http=null;ExecutorService httpWorkers=Executors.newFixedThreadPool(6);
        try{
            ServerMain app=new ServerMain(store,engine,password(dir));
            http=HttpServer.create(new InetSocketAddress("127.0.0.1",8787),32);
            app.register(http);http.setExecutor(httpWorkers);
            HttpServer server=http;
            Runtime.getRuntime().addShutdownHook(new Thread(()->{
                engine.close();server.stop(1);httpWorkers.shutdownNow();
                try{store.close();}catch(IOException ignored){}
            }));
            http.start();engine.launch();
            if("1".equals(System.getenv("MAHLIN_SERVICE"))){
                Thread watcher=new Thread(()->{
                    Path stop=dir.resolve("service-stop.request");
                    try{while(!Thread.currentThread().isInterrupted()){
                        if(Files.exists(stop)){System.exit(0);return;}
                        Thread.sleep(500);
                    }}catch(InterruptedException ignored){Thread.currentThread().interrupt();}
                },"SCM-stop-watcher");watcher.setDaemon(true);watcher.start();
            }
            System.out.println("MAHLIN 3.2.0 | paper only | http://127.0.0.1:8787");
            System.out.println("Username: mahlin");
            if(!"1".equals(System.getenv("MAHLIN_SERVICE")))System.out.println("Password file: "+dir.resolve("dashboard-password.txt"));
        }catch(Exception ex){if(http!=null)http.stop(0);engine.close();httpWorkers.shutdownNow();store.close();throw ex;}
    }
    void register(HttpServer http){http.createContext("/",this::handle);}
    private void handle(HttpExchange x) throws IOException {
        try{
            Headers h=x.getResponseHeaders();
            h.set("Cache-Control","no-store");h.set("X-Content-Type-Options","nosniff");h.set("X-Frame-Options","DENY");h.set("Referrer-Policy","no-referrer");
            h.set("Content-Security-Policy","default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data:; base-uri 'none'; form-action 'self'; frame-ancestors 'none'");
            String auth=x.getRequestHeaders().getFirst("Authorization");
            if(auth==null||!MessageDigest.isEqual(credentials,auth.getBytes(StandardCharsets.UTF_8))){
                if(auth!=null&&limited(System.currentTimeMillis())){
                    h.set("Retry-After","30");
                    send(x,429,"text/plain","Try later".getBytes(StandardCharsets.UTF_8));return;
                }
                h.set("WWW-Authenticate","Basic realm=\"MAHLIN private dashboard\", charset=\"UTF-8\"");
                send(x,401,"text/plain; charset=utf-8","Authentication required".getBytes(StandardCharsets.UTF_8));return;
            }
            String path=x.getRequestURI().getPath(),method=x.getRequestMethod();
            if("GET".equals(method)){
                if("/".equals(path)){send(x,200,"text/html; charset=utf-8",page);return;}
                if("/api/markets".equals(path)){json(x,200,engine.desk.markets());return;}
                if("/api/tabdeal".equals(path)){String raw=x.getRequestURI().getRawQuery();
                    json(x,200,engine.desk.tabdeal(raw==null?null:URLDecoder.decode(raw,StandardCharsets.UTF_8)));return;}
                if("/api/shadow".equals(path)){json(x,200,engine.shadow.status(System.currentTimeMillis()));return;}
                if("/api/research".equals(path)){json(x,200,research.evidence());return;}
                if("/api/research/live".equals(path)){String raw=x.getRequestURI().getRawQuery();Map<String,String> q=new HashMap<>();if(raw!=null)for(String item:raw.split("&")){String[] a=item.split("=",2);if(a.length==2)q.put(a[0],URLDecoder.decode(a[1],StandardCharsets.UTF_8));}json(x,200,research.analyze(PaperMarket.symbol(q.getOrDefault("symbol","BTCUSDT")),ServerDesk.market(q.getOrDefault("market","SPOT")),System.currentTimeMillis()));return;}
                if("/api/state".equals(path)){json(x,200,status());return;}
                if("/api/analysis".equals(path)){json(x,200,analysis(x.getRequestURI().getRawQuery()));return;}
            }
            if("POST".equals(method)){
                // Cross-site forms cannot set this header; no CORS/OPTIONS permissions are provided.
                if(!"1".equals(x.getRequestHeaders().getFirst("X-Mahlin-Action"))||
                   !"application/json".equalsIgnoreCase(x.getRequestHeaders().getFirst("Content-Type"))){
                    json(x,403,Map.of("error","Request rejected"));return;
                }
                byte[] body=x.getRequestBody().readNBytes(8193);
                if(body.length>8192){json(x,413,Map.of("error","Request too large"));return;}
                JsonObject p=JsonParser.parseString(new String(body,StandardCharsets.UTF_8)).getAsJsonObject();
                if("/api/shadow".equals(path)){engine.shadow.configure(p.get("market").getAsString(),p.get("enabled").getAsBoolean());json(x,200,Map.of("ok",true));return;}
                if("/api/settings".equals(path)){engine.desk.settings(p);json(x,200,Map.of("ok",true));return;}
                if("/api/preview".equals(path)||"/api/open".equals(path)){
                    json(x,200,engine.desk.manual(p,"/api/open".equals(path)));return;}
                if("/api/emergency".equals(path)||"/api/resume".equals(path)){
                    if(!p.has("confirmed")||!p.get("confirmed").getAsBoolean())throw new IllegalArgumentException("تأیید لازم است");
                    engine.emergency("/api/emergency".equals(path));json(x,200,Map.of("ok",true));return;
                }
                if("/api/start".equals(path)||"/api/scan".equals(path)){
                    engine.configure(p.get("market").getAsString(),p.get("leverage").getAsBigDecimal().intValueExact(),
                        p.get("margin").getAsDouble(),p.get("risk").getAsDouble(),p.get("confirm").getAsBoolean(),p.get("managed").getAsBoolean(),
                        p.get("hours").getAsBigDecimal().intValueExact(),"/api/start".equals(path),p.has("all")&&p.get("all").getAsBoolean());
                    json(x,200,Map.of("ok",true));return;
                }
                if("/api/stop".equals(path)){engine.runner(p.get("market").getAsString()).stop();json(x,200,Map.of("ok",true));return;}
                if("/api/manage".equals(path)){
                    engine.manage(p.get("id").getAsString(),p.get("percent").getAsBigDecimal().intValueExact(),p.get("qty").getAsDouble());
                    json(x,200,Map.of("ok",true));return;
                }
                if("/api/close".equals(path)){String id=p.get("id").getAsString();if(!id.matches("P[0-9]{1,19}"))throw new IllegalArgumentException("شناسه نامعتبر");
                    engine.closePosition(id);json(x,200,Map.of("ok",true));return;}
            }
            json(x,404,Map.of("error","Not found"));
        }catch(IllegalArgumentException|IllegalStateException|NullPointerException|ArithmeticException|JsonParseException ex){
            // Expose model validation errors only, not stack traces or URLs.
            String msg=ex.getMessage();json(x,400,Map.of("error",msg!=null&&msg.matches("(?s).*[\\u0600-\\u06FF].*")?msg:"درخواست نامعتبر"));
        }catch(Exception ex){json(x,503,Map.of("error","دریافت داده یا ذخیره ناموفق: "+ServerEngine.diagnostic(ex)));}
        finally{x.close();}
    }
    Map<String,Object> status(){
        ServerStore.State s=store.snapshot();PaperLedger.Account a=s.account;long now=System.currentTimeMillis();
        Map<String,Object> m=new LinkedHashMap<>();m.put("version","3.3.0");m.put("paperOnly",true);m.put("now",now);m.put("state",s);
        m.put("equity",a.equity());m.put("realized",a.realized());m.put("openRisk",a.openRisk());m.put("riskBlock",PaperLedger.autoBlock(a,now));
        m.put("engines",Map.of("SPOT",Map.of("phase",engine.spot.phase(s.spot.generation),"error",engine.spot.scanError()),
            "FUTURES",Map.of("phase",engine.futures.phase(s.futures.generation),"error",engine.futures.scanError())));
        m.put("quoteError",engine.quoteError());m.put("uptimeSeconds",Math.max(0,(now-started)/1000));
        Map<String,Object> wallets=new LinkedHashMap<>();
        for(String market:List.of("SPOT","FUTURES"))wallets.put(market,Map.of("cash",a.free(market),"equity",a.walletEquity(market),"openRisk",a.walletRisk(market),"dayLoss",a.walletDayLoss(market),"dailyLimit",a.walletLimit(market),"lossStreak",a.streak(market),"block",PaperLedger.marketBlock(a,market,now)));
        m.put("wallets",wallets);m.put("emergency",a.emergency);
        List<Map<String,Object>> positions=new ArrayList<>();
        for(PaperLedger.Position p:a.open)positions.add(Map.of("id",p.id,"breakEven",p.breakEven(),"liquidation",p.liquidationReference(),"net",p.netAt(p.lastPrice),"stale",p.quoteFailed||now-p.lastTime>120000||p.lastTime>now+2000,"gapRisk",p.gapRisk(),"fundingEstimated",p.fundingEstimated));
        m.put("report",PaperReport.analyze(a,now));m.put("positions",positions);return m;
    }
    private Map<String,Object> analysis(String raw) throws Exception {
        Map<String,String> q=new HashMap<>();
        if(raw!=null)for(String item:raw.split("&")){String[] pair=item.split("=",2);if(pair.length==2)q.put(pair[0],URLDecoder.decode(pair[1],StandardCharsets.UTF_8));}
        String symbol=PaperMarket.symbol(q.getOrDefault("symbol","BTCUSDT")),frame=q.getOrDefault("frame","1h");
        if(!List.of(Market.FRAMES).contains(frame))throw new IllegalArgumentException("بازه نامعتبر");
        String market=ServerDesk.market(q.getOrDefault("market","SPOT"));
        String key=market+":"+symbol+":"+frame;long now=System.currentTimeMillis();
        synchronized(cache){Cached old=cache.get(key);if(old!=null&&now-old.at<30000)return old.data;}
        if(!analysisBusy.compareAndSet(false,true))throw new IllegalStateException("تحلیل دیگری در حال اجرا است");
        try{
            Indicators.Result data=PaperMarket.technical(symbol,market,frame);
            Map<String,Object> result=ServerAnalysis.values(data);
            result.put("market",market);result.put("risk",data.risk);result.put("reasons",data.reasons);
            result.put("plan",PaperSignal.evaluate(symbol,market,frame,data));
            if(data.candles.length>=56){
                result.put("backtest",PaperBacktest.simulate(data.candles,symbol,market,frame,true));
                result.put("fixed",PaperBacktest.simulate(data.candles,symbol,market,frame,false));
            }
            result.put("symbol",symbol);result.put("frame",frame);
            synchronized(cache){if(cache.size()>=32)cache.clear();cache.put(key,new Cached(System.currentTimeMillis(),result));}
            return result;
        }finally{analysisBusy.set(false);}
    }
    private static void json(HttpExchange x,int code,Object o)throws IOException{send(x,code,"application/json; charset=utf-8",ServerStore.JSON.toJson(o).getBytes(StandardCharsets.UTF_8));}
    private static void send(HttpExchange x,int code,String type,byte[] body)throws IOException{
        x.getResponseHeaders().set("Content-Type",type);x.sendResponseHeaders(code,body.length);
        try(OutputStream out=x.getResponseBody()){out.write(body);}
    }
}

