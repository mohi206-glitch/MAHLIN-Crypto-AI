package com.mahlin.crypto;

import com.google.gson.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

final class LiveFeed extends WebSocketListener {
    static final class Tick {
        final String id;
        final double price;
        final long time;
        Tick(String id,double price,long time){this.id=id;this.price=price;this.time=time;}
        boolean fresh(long now){return time>=now-10000&&time<=now+2000&&price>0&&Double.isFinite(price);}
    }
    static Tick decode(String raw){
        JsonObject root=JsonParser.parseString(raw).getAsJsonObject();
        if(!root.has("topic")||!root.has("data"))return null;
        String topic=root.get("topic").getAsString();
        JsonElement element=root.get("data");
        if(element.isJsonArray()){
            JsonArray arr=element.getAsJsonArray();
            if(arr.size()==0)return null;
            element=arr.get(arr.size()-1);
        }
        JsonObject o=element.getAsJsonObject();
        if("realtimes".equals(topic))
            return new Tick(o.get("s").getAsString(),o.get("c").getAsDouble(),o.get("t").getAsLong());
        if("markPrice".equals(topic))
            return new Tick(o.get(o.has("symbolId")?"symbolId":"symbol").getAsString(),
                o.get(o.has("price")?"price":"markPrice").getAsDouble(),o.get("time").getAsLong());
        return null;
    }
    static final OkHttpClient client=new OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS)
        .readTimeout(0,TimeUnit.MILLISECONDS).followRedirects(false).followSslRedirects(false).build();
    private WebSocket socket;
    private boolean ready;
    private long retry,heartbeat,last;
    private final Set<String> wanted=new HashSet<>();
    private final Map<String,Tick> ticks=new HashMap<>();
    static String id(String symbol,String market){
        return PaperSignal.FUTURES.equals(market)?PaperMarket.contract(symbol):symbol;
    }
    private void send(Set<String> ids,String event){
        for(String topic:new String[]{"realtimes","markPrice"}){
            StringJoiner names=new StringJoiner(",");
            for(String s:ids)if(s.endsWith("-SWAP-USDT")==topic.equals("markPrice"))names.add(s);
            if(names.length()==0)continue;
            JsonObject msg=new JsonObject();msg.addProperty("symbol",names.toString());
            msg.addProperty("topic",topic);msg.addProperty("event",event);
            JsonObject params=new JsonObject();params.addProperty("binary",false);msg.add("params",params);
            socket.send(msg.toString());
        }
    }
    synchronized void stop(){
        if(socket!=null)socket.cancel();
        socket=null;ready=false;ticks.clear();wanted.clear();
    }
    synchronized void sync(Set<String> ids){
        long now=System.currentTimeMillis();
        if(ids.isEmpty()){stop();return;}
        if(socket!=null&&now-last>35000){stop();retry=now+3000;}
        if(ready){
            Set<String> remove=new HashSet<>(wanted);remove.removeAll(ids);
            Set<String> add=new HashSet<>(ids);add.removeAll(wanted);
            send(remove,"cancel");send(add,"sub");
            if(now-heartbeat>20000){socket.send("{\"ping\":"+now+"}");heartbeat=now;}
        }
        wanted.clear();wanted.addAll(ids);ticks.keySet().retainAll(ids);
        if(socket==null&&now>=retry){
            last=now;heartbeat=now;
            socket=client.newWebSocket(new Request.Builder().url("wss://stream.toobit.com/quote/ws/v1").build(),this);
        }
    }
    synchronized Tick get(String id){return ticks.get(id);}
    @Override public synchronized void onOpen(WebSocket ws,Response response){
        if(socket!=ws){ws.cancel();return;}
        ready=true;send(wanted,"sub");
    }
    @Override public synchronized void onMessage(WebSocket ws,String raw){
        if(ws!=socket||raw.length()>65536)return;
        try{
            Tick t=decode(raw);
            if(t==null||!wanted.contains(t.id))return;
            last=System.currentTimeMillis();
            Tick prev=ticks.get(t.id);
            if(t.fresh(last)&&(prev==null||prev.time<=t.time))ticks.put(t.id,t);
        }catch(RuntimeException ignored){}
    }
    @Override public synchronized void onFailure(WebSocket ws,Throwable error,Response response){
        if(ws==socket){socket=null;ready=false;ticks.clear();retry=System.currentTimeMillis()+5000;}
    }
    @Override public void onClosing(WebSocket ws,int code,String reason){ws.close(1000,null);onFailure(ws,null,null);}
}
