package com.mahlin.crypto;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import com.google.gson.*;
import org.json.*;
import static com.mahlin.crypto.ServerResearch.*;

/** Read-only UI for the frozen 3.3 research candidates. No execution route exists. */
final class ServerResearchPanel {
    interface Feed {Bar[] bars(String symbol,String market,String frame,long now)throws Exception;}
    static class Live implements Feed {
        public Bar[] bars(String symbol,String market,String frame,long now)throws Exception{
            String instrument=market.equals("FUTURES")?PaperMarket.contract(symbol):symbol;
            long duration=switch(frame){case "15m"->STEP;case "1h"->HOUR;case "4h"->FOUR;default->throw new IllegalArgumentException("Invalid research frame");};
            JSONArray data=new JSONArray(Market.get(Market.QUOTE+"klines?symbol="+instrument+"&interval="+frame+"&limit=160"));
            return parse(data,duration,now);
        }
    }
    static Bar[] parse(JSONArray data,long step,long now){
        if(data.length()>1000)throw new IllegalArgumentException("Oversized candle response");
        TreeMap<Long,Bar> rows=new TreeMap<>();
        for(int i=0;i<data.length();i++){
            JSONArray r=data.getJSONArray(i);long start=r.getLong(0);if(start<=0||start%step!=0||start>now+step)throw new IllegalArgumentException("Misaligned source candle");
            long t=start+step-1;if(t>=now)continue;Bar b=new Bar(t,r.getDouble(1),r.getDouble(2),r.getDouble(3),r.getDouble(4),r.getDouble(5),r.getDouble(7));
            if(rows.put(t,b)!=null)throw new IllegalArgumentException("Duplicate source candle");
        }
        Bar[] b=rows.values().toArray(Bar[]::new);validate(b,step);if(now-b[b.length-1].time()>step+60000)throw new IllegalArgumentException("Stale source candles");
        return b;
    }
    final JsonObject report;final Feed feed;private final AtomicBoolean busy=new AtomicBoolean();
    private final Map<String,Map<String,Object>> cache=new LinkedHashMap<>();
    ServerResearchPanel(){this(new Live(),load());}
    ServerResearchPanel(Feed feed,JsonObject report){this.feed=feed;this.report=report.deepCopy();}
    static JsonObject load(){
        try(InputStream in=ServerResearchPanel.class.getResourceAsStream("/research-results.json")){
            if(in==null)throw new IOException("Research report missing");
            byte[] data=in.readNBytes(65537);if(data.length>65536)throw new IOException("Research report too large");
            JsonObject report=JsonParser.parseString(new String(data,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            if(!report.has("selected")||report.get("qualifiedForActive").getAsBoolean())throw new IOException("Unsafe research report");
            for(String market:List.of("SPOT","FUTURES"))if(!report.getAsJsonObject("selected").has(market))throw new IOException("Missing research market");
            return report;
        }catch(Exception e){return new JsonObject();}
    }
    Map<String,Object> evidence(){return Map.of("available",report.has("selected"),"executionEnabled",false,"report",report.deepCopy(),"symbols",SYMBOLS);}
    static void validateFrame(Bar[] b,long step,long now){validate(b,step);long t=b[b.length-1].time();if(t>=now||now-t>step+60000)throw new IllegalArgumentException("Stale or future research bar");}
    Map<String,Object> analyze(String symbol,String market,long now)throws Exception{
        if(!List.of(SYMBOLS).contains(symbol)||!List.of("SPOT","FUTURES").contains(market))throw new IllegalArgumentException("نماد یا بازار پژوهشی نامعتبر");
        if(!report.has("selected"))throw new IllegalStateException("گزارش پژوهش معتبر نیست");
        String key=market+":"+symbol;
        synchronized(cache){Map<String,Object> old=cache.get(key);if(old!=null&&now-(long)old.get("checked")<15000)return old;}
        if(!busy.compareAndSet(false,true))throw new IllegalStateException("تحلیل ساختاری دیگری در حال اجراست");
        try{
            Bar[] b=feed.bars(symbol,market,"15m",now),h=feed.bars(symbol,market,"1h",now),f=feed.bars(symbol,market,"4h",now);
            validateFrame(b,STEP,now);validateFrame(h,HOUR,now);validateFrame(f,FOUR,now);
            Feature x=feature(b,b.length-1,h,at(h,b[b.length-1].time()),f,at(f,b[b.length-1].time()));
            if(x==null)throw new IllegalArgumentException("داده کافی برای تحلیل ساختار نیست");
            JsonObject m=report.getAsJsonObject("selected").getAsJsonObject(market);
            Config cfg=ServerStore.JSON.fromJson(m.get("candidate"),Config.class);double[] w=ServerStore.JSON.fromJson(m.get("weights"),double[].class);
            if(!grid().contains(cfg)||w==null||w.length!=10||Arrays.stream(w).anyMatch(z->!Double.isFinite(z)))throw new IllegalStateException("مدل پژوهشی نامعتبر");
            boolean fu=market.equals("FUTURES");int structural=direction(x,cfg,fu,1);double lp=probability(x,1,w),sp=probability(x,-1,w);
            int hypothetical=direction(x,cfg,fu,structural==1?lp:sp);
            Map<String,Object> result=new LinkedHashMap<>();result.put("market",market);result.put("symbol",symbol);result.put("checked",now);result.put("time",x.time());
            result.put("feature",x);result.put("candidate",cfg);result.put("longProbability",lp);if(fu)result.put("shortProbability",sp);
            result.put("structural",structural);result.put("hypothetical",hypothetical);result.put("action","WAIT");result.put("executionEnabled",false);
            result.put("reason","راهبرد پژوهشی؛ مجوز ورود خودکار ندارد");
            synchronized(cache){if(cache.size()>=24)cache.clear();cache.put(key,result);}return result;
        }finally{busy.set(false);}
    }
}
