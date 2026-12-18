package com.mahlin.crypto;

import org.json.*;
import java.util.*;
import java.io.IOException;
import java.net.URLEncoder;

final class PaperMarket {
    static final class Price {
        final String symbol,market; final double price; final long time;
        Price(String symbol,String market,double price,long time){this.symbol=symbol;this.market=market;this.price=price;this.time=time;}
        boolean fresh(long now){return Double.isFinite(price)&&price>0&&time>0&&now-time<=120000L&&time-now<=60000L;}
        String key(){return market+":"+symbol;}
    }
    static String symbol(String raw){
        String x=raw.trim().toUpperCase(Locale.ROOT);
        if(!x.endsWith("USDT"))x+="USDT";
        if(!x.matches("[A-Z0-9]{1,24}USDT"))throw new IllegalArgumentException("Invalid USDT symbol");
        return x;
    }
    static String base(String raw){return raw.endsWith("USDT")?raw.substring(0,raw.length()-4):raw;}
    private static Set<String> futures;private static long cached;
    static synchronized boolean futureExists(String symbol)throws Exception{
        long now=System.currentTimeMillis();
        if(futures==null||now<cached||now-cached>600000L){
            JSONArray a=new JSONObject(Market.get(Market.FUTURES+"exchangeInfo")).getJSONArray("symbols");
            Set<String> valid=new HashSet<>();
            for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);
                if("TRADING".equals(o.optString("status"))&&"PERPETUAL".equals(o.optString("contractType"))&&"USDT".equals(o.optString("quoteAsset")))valid.add(o.getString("symbol"));
            }
            if(valid.isEmpty())throw new IOException("No futures markets");futures=valid;cached=now;
        }
        return futures.contains(symbol);
    }
    static boolean exists(String symbol,String market)throws Exception{
        if(PaperSignal.FUTURES.equals(market))return futureExists(symbol);
        if(!PaperSignal.SPOT.equals(market))return false;
        return Market.activeCatalog().containsKey(symbol);
    }
    static Price quote(String raw,String market)throws Exception{
        String symbol=symbol(raw);
        if(!exists(symbol,market))throw new IOException("Market not available");
        String q=URLEncoder.encode(symbol,"UTF-8");
        JSONObject o;
        double p;long t;
        if(PaperSignal.FUTURES.equals(market)){
            o=new JSONObject(Market.get(Market.FUTURES+"premiumIndex?symbol="+q));p=doubleValue(o,"markPrice");t=o.getLong("time");
            if(!symbol.equals(o.optString("symbol")))throw new IOException("Wrong symbol");
        }else{
            JSONArray recent=new JSONArray(Market.get(Market.BINANCE+"trades?symbol="+q+"&limit=1"));
            if(recent.length()!=1)throw new IOException("No recent trade");
            o=recent.getJSONObject(0);p=doubleValue(o,"price");t=o.getLong("time");
        }
        Price out=new Price(symbol,market,p,t);
        if(!out.fresh(System.currentTimeMillis()))throw new IOException("Stale price");
        return out;
    }
    private static double doubleValue(JSONObject o,String key)throws JSONException{return Double.parseDouble(o.getString(key));}
    static Indicators.Result technical(String raw,String market,String frame)throws Exception{
        String symbol=symbol(raw);if(!exists(symbol,market))throw new IOException("Market not available");
        return Market.technicalOn(PaperSignal.FUTURES.equals(market)?Market.FUTURES:Market.BINANCE,symbol,frame);
    }
    static PaperSignal.Plan plan(String raw,String market,String frame)throws Exception{return PaperSignal.evaluate(symbol(raw),market,frame,technical(raw,market,frame));}
}
