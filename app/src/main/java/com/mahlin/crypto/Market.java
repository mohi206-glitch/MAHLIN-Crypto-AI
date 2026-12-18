package com.mahlin.crypto;

import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;

final class Market {
    static final String BINANCE = "https://data-api.binance.vision/api/v3/";
    static final String FUTURES = "https://fapi.binance.com/fapi/v1/";
    static final String TABDEAL = "https://api1.tabdeal.org/r/api/v1/";
    static final String[] WATCH = {"BTC","ETH","SOL","SUI","LDO","LUMIA","TUT"};
    static final String[] FRAMES = {"15m","1h","4h","1d"};

    private static final java.util.concurrent.ConcurrentHashMap<String,Long> PAUSE=new java.util.concurrent.ConcurrentHashMap<>();
    private static void validateStatus(HttpURLConnection c,int status)throws IOException{
        if(status==200)return;
        if(status==429||status==418){
            long seconds=120;
            try{seconds=Math.max(60,Math.min(86400,Long.parseLong(c.getHeaderField("Retry-After"))));}catch(Exception ignored){}
            PAUSE.merge(c.getURL().getHost(),android.os.SystemClock.elapsedRealtime()+seconds*1000L,Math::max);
        }
        throw new HttpError(status);
    }
    static void validateEndpoint(String raw)throws IOException{
        URL url=new URL(raw);
        String host=url.getHost(),path=url.getPath();
        boolean allowed=("data-api.binance.vision".equals(host)&&Arrays.asList("/api/v3/time","/api/v3/exchangeInfo","/api/v3/ticker/24hr","/api/v3/klines","/api/v3/trades").contains(path))
            ||("api1.tabdeal.org".equals(host)&&Arrays.asList("/r/api/v1/exchangeInfo","/r/api/v1/trades").contains(path))
            ||("fapi.binance.com".equals(host)&&Arrays.asList("/fapi/v1/time","/fapi/v1/exchangeInfo","/fapi/v1/premiumIndex","/fapi/v1/klines").contains(path));
        if(!"https".equals(url.getProtocol())||url.getUserInfo()!=null||(url.getPort()!=-1&&url.getPort()!=443)||!allowed||url.getRef()!=null)
           throw new IOException("Unapproved market endpoint");
    }
    static HttpURLConnection connection(String raw)throws IOException{
        validateEndpoint(raw);URL url=new URL(raw);
        if(android.os.SystemClock.elapsedRealtime()<PAUSE.getOrDefault(url.getHost(),0L))throw new HttpError(429);
        HttpURLConnection c=(HttpURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setRequestMethod("GET");
        c.setRequestProperty("Accept","application/json");
        return c;
    }
    static String get(String url) throws Exception {
        HttpURLConnection c = connection(url);
        c.setConnectTimeout(7000); c.setReadTimeout(10000);
        c.setRequestProperty("Accept","application/json");
        try {
            int status = c.getResponseCode();
            validateStatus(c,status);
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] b = new byte[8192]; int n;
                while ((n = in.read(b)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (out.size() + n > 16000000) throw new IOException("Response too large");
                    out.write(b,0,n);
                }
                return out.toString("UTF-8");
            }
        } finally { c.disconnect(); }
    }
    static class Quote {
        final String symbol, base, price;
        final double change, volume; final long closeTime, count;
        Quote(String symbol,String base,String price,double change,double volume,long closeTime,long count) {
            this.symbol=symbol; this.base=base; this.price=price; this.change=change; this.volume=volume;this.closeTime=closeTime;this.count=count;
        }
        boolean fresh(long now){return closeTime>0 && now-closeTime<=180000L && closeTime-now<=60000L && count!=0&&volume>0;}
    }
    static class Snapshot {
        final ArrayList<Quote> rows = new ArrayList<>();
        final HashMap<String,Quote> byBase = new HashMap<>();
        long received; int expected;
        boolean fresh(long now){return received>0 && now-received<=180000L && received-now<=60000L;}
    }
    // Stream heavy catalog and ticker responses without holding the entire JSON in RAM.
    interface ReaderParser<T>{T parse(Reader r) throws Exception;}
    static class HttpError extends IOException {
        final int status;
        HttpError(int status){super("HTTP "+status);this.status=status;}
    }
    static class BoundedStream extends FilterInputStream {
        long count; final long limit=128L*1024*1024;
        BoundedStream(InputStream in){super(in);}
        void check(int n)throws IOException{
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(n>0 && (count+=n)>limit)throw new IOException("Stream exceeds 128 MB");
        }
        @Override public int read()throws IOException{int b=in.read();check(b<0?0:1);return b;}
        @Override public int read(byte[] b,int off,int len)throws IOException{int n=in.read(b,off,len);check(n);return n;}
    }
    static <T> T stream(String url,ReaderParser<T> parser) throws Exception{
        HttpURLConnection c=connection(url);
        c.setConnectTimeout(9000);c.setReadTimeout(20000);
        c.setRequestProperty("Accept","application/json");
        try{
            int status=c.getResponseCode();
            validateStatus(c,status);
            try(Reader reader=new BufferedReader(new InputStreamReader(new BoundedStream(c.getInputStream()),"UTF-8"),16384)){
                return parser.parse(reader);
            }
        }finally{c.disconnect();}
    }
    private static volatile Map<String,String> catalog;
    private static volatile long catalogTime;
    static synchronized Map<String,String> activeCatalog() throws Exception{
        long now=System.currentTimeMillis();
        if(catalog!=null && now>=catalogTime && now-catalogTime<10*60*1000L)return catalog;
        Map<String,String> result;
        try{
            result=stream(BINANCE+"exchangeInfo?permissions=SPOT&showPermissionSets=false&symbolStatus=TRADING",BinanceParser::active);
        }catch(HttpError e){
            if(e.status!=400)throw e;
            result=stream(BINANCE+"exchangeInfo",BinanceParser::active);
        }
        catalog=Collections.unmodifiableMap(result);catalogTime=System.currentTimeMillis();
        return catalog;
    }
    static Snapshot binance() throws Exception {
        final Map<String,String> active;
        try{active=activeCatalog();}catch(Exception e){throw new IOException("exchangeInfo: "+e.getMessage(),e);}
        List<BinanceParser.Ticker> tickers;
        try{
            try{tickers=stream(BINANCE+"ticker/24hr?type=MINI&symbolStatus=TRADING",r->BinanceParser.tickers(r,active));}
            catch(HttpError e){if(e.status!=400)throw e;tickers=stream(BINANCE+"ticker/24hr",r->BinanceParser.tickers(r,active));}
        }catch(Exception e){throw new IOException("ticker/24hr: "+e.getMessage(),e);}
        Snapshot s=new Snapshot();
        for(BinanceParser.Ticker t:tickers){
            Quote q=new Quote(t.symbol,t.base,t.price,t.change,t.volume,t.closeTime,t.count);s.rows.add(q);s.byBase.put(q.base,q);
        }
        s.expected=active.size();s.received=System.currentTimeMillis();return s;
    }
    static class TabMarket {
        final String symbol,base,quote;
        TabMarket(String symbol,String base,String quote){this.symbol=symbol;this.base=base;this.quote=quote;}
    }
    static List<TabMarket> tabdeal() throws Exception {
        JSONArray a=new JSONArray(get(TABDEAL+"exchangeInfo?limit=1000"));
        List<TabMarket> rows=new ArrayList<>();
        for(int i=0;i<a.length();i++){
            JSONObject o=a.getJSONObject(i);String quote=o.optString("quoteAsset");
            if("TRADING".equals(o.optString("status")) && o.optBoolean("isSpotTradingAllowed",true)
                && ("IRT".equals(quote)||"USDT".equals(quote)))
                rows.add(new TabMarket(o.getString("symbol"),o.getString("baseAsset"),quote));
        }
        if(rows.isEmpty())throw new IOException("No Tabdeal markets");
        return rows;
    }
    static class Trade {
        final String price;final long time;
        Trade(String price,long time){this.price=price;this.time=time;}
    }
    static Trade trade(TabMarket m) throws Exception {
        JSONArray a=new JSONArray(get(TABDEAL+"trades?symbol="+URLEncoder.encode(m.symbol,"UTF-8")+"&limit=1"));
        if(a.length()==0)throw new IOException("No recent trades");
        JSONObject t=a.getJSONObject(0);
        String p=t.getString("price");long time=t.getLong("time");
        if(!Double.isFinite(Double.parseDouble(p))||!(Double.parseDouble(p)>0)||time<=0)throw new IOException("Invalid trade");
        return new Trade(p,time);
    }
    static Indicators.Result technical(String symbol,String frame) throws Exception {return technicalOn(BINANCE,symbol,frame);}
    static Indicators.Result technicalOn(String base,String symbol,String frame) throws Exception {
        if(!Arrays.asList(FRAMES).contains(frame))throw new IOException("Invalid interval");
        // Server time before candle fetch: never treat a candle that was open at request start as closed.
        long now=new JSONObject(get(base+"time")).getLong("serverTime");
        JSONArray a=new JSONArray(get(base+"klines?symbol="+URLEncoder.encode(symbol,"UTF-8")+"&interval="+frame+"&limit=251"));
        ArrayList<Indicators.Candle> c=new ArrayList<>();
        for(int i=0;i<a.length();i++){
            JSONArray row=a.getJSONArray(i);
            long closeAt=row.getLong(6);
            if(closeAt>=now)continue;
            c.add(new Indicators.Candle(row.getDouble(1),row.getDouble(2),row.getDouble(3),row.getDouble(4),row.getDouble(5),closeAt));
        }
        long period="15m".equals(frame)?900000L:"1h".equals(frame)?3600000L:"4h".equals(frame)?14400000L:86400000L;
        if(c.isEmpty() || now-c.get(c.size()-1).time>period+60000L)throw new IOException("Stale candles");
        Indicators.validateSpacing(c,period);return Indicators.calculate(c);
    }
}

