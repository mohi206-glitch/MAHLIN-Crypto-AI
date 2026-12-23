package com.mahlin.crypto;

import org.json.*;
import java.util.*;
import java.io.IOException;
import java.net.URLEncoder;

final class PaperMarket {
    static final class Price {
        final String symbol,market; final double price; final long time;
        int maxLev=5; boolean fundingUnavailable; TreeMap<Long,Double> settlements=new TreeMap<>(),settlementPrices=new TreeMap<>();
        Price(String symbol,String market,double price,long time){this.symbol=symbol;this.market=market;this.price=price;this.time=time;}
        boolean fresh(long now){return Double.isFinite(price)&&price>0&&time>0&&now-time<=120000L&&time<=now;}
        boolean entryFresh(long now){return fresh(now)&&now-time<=10000L&&time-now<=2000L;}
        String key(){return market+":"+symbol;}
    }
    static String symbol(String raw){
        String x=raw.trim().toUpperCase(Locale.ROOT);
        if(!x.endsWith("USDT"))x+="USDT";
        if(!x.matches("[A-Z0-9]{1,24}USDT"))throw new IllegalArgumentException("Invalid USDT symbol");
        return x;
    }
    static String base(String raw){return raw.endsWith("USDT")?raw.substring(0,raw.length()-4):raw;}
    static String contract(String symbol){return base(symbol)+"-SWAP-USDT";}
    private static Map<String,Integer> futures=new HashMap<>();
    private static long cached;
    static synchronized int leverageLimit(String symbol)throws Exception{
        long now=System.currentTimeMillis();
        if(futures.isEmpty()||now<cached||now-cached>600000L){
            JSONArray a=new JSONObject(Market.get(Market.TOOBIT+"exchangeInfo")).getJSONArray("contracts");
            Map<String,Integer> valid=new HashMap<>();
            for(int i=0;i<a.length();i++){
                JSONObject o=a.getJSONObject(i);
                if(!"TRADING".equals(o.optString("status"))||!"USDT".equals(o.optString("marginToken"))||o.optBoolean("inverse"))continue;
                JSONArray risk=o.optJSONArray("riskLimits");
                double rate=risk==null||risk.length()==0?1:risk.getJSONObject(0).optDouble("initialMargin",1);
                if(rate>0&&rate<=1)valid.put(o.getString("symbol"),Math.min(5,(int)Math.floor(1/rate)));
            }
            if(valid.isEmpty())throw new IOException("No futures markets");
            futures=valid;cached=now;
        }
        return futures.getOrDefault(contract(symbol),0);
    }
    static synchronized List<String> futuresUniverse()throws Exception{
        leverageLimit("BTCUSDT");
        return futures.keySet().stream().filter(s->s.matches("[A-Z0-9]{1,24}-SWAP-USDT")).map(s->s.replace("-SWAP-USDT","USDT")).sorted().toList();
    }
    static final Map<String,Long> settlementAttempt=new java.util.concurrent.ConcurrentHashMap<>();
    static final Map<String,Double> settlementCache=new java.util.concurrent.ConcurrentHashMap<>();
    static void settlementMark(Price out,String id,long t){
        String key=id+":"+t;Double px=settlementCache.get(key);
        if(px==null&&settlementAttempt.getOrDefault(key,0L)<System.currentTimeMillis()-60000)try{
            if(settlementAttempt.size()>2048)settlementAttempt.clear();settlementAttempt.put(key,System.currentTimeMillis());
            JSONObject response=new JSONObject(Market.get(Market.QUOTE+"markPrice/klines?symbol="+id+"&interval=1m&from="+t+"&to="+(t+60000)+"&limit=2"));
            JSONArray data=response.getJSONArray("data");
            for(int i=0;i<data.length();i++){
                JSONObject k=data.getJSONObject(i);
                if(id.equals(k.getString("symbol"))&&k.getLong("time")==t){
                    double x=k.getDouble("open");if(Double.isFinite(x)&&x>0){px=x;if(settlementCache.size()>2048)settlementCache.clear();settlementCache.put(key,px);}break;
                }
            }
        }catch(Exception ignored){/* ledger records fallback as estimated */}
        if(px!=null)out.settlementPrices.put(t,px);
    }
    static boolean exists(String symbol,String market)throws Exception{
        return PaperSignal.FUTURES.equals(market)?leverageLimit(symbol)>0:PaperSignal.SPOT.equals(market)&&Market.activeCatalog().containsKey(symbol);
    }
    static Price quote(String raw,String market)throws Exception{
        String symbol=symbol(raw);
        if(!exists(symbol,market))throw new IOException("بازار در توبیت فعال نیست");
        Price out;
        if(PaperSignal.FUTURES.equals(market)){
            String id=contract(symbol);
            JSONObject o=new JSONObject(Market.get(Market.QUOTE+"markPrice?symbol="+id));
            if(!id.equals(o.getString("symbolId")))throw new IOException("Wrong contract");
            out=new Price(symbol,market,o.getDouble("price"),o.getLong("time"));
            out.maxLev=leverageLimit(symbol);
            try{JSONArray rates=new JSONArray(Market.get(Market.TOOBIT+"futures/historyFundingRate?symbol="+id+"&limit=100"));
            for(int i=0;i<rates.length();i++){
                JSONObject r=rates.getJSONObject(i);
                long t=r.getLong("settleTime"); double rate=r.getDouble("settleRate");
                if(!id.equals(r.getString("symbol"))||!Double.isFinite(rate))throw new IOException("Invalid funding");
                if(t<=out.time)out.settlements.put(t,rate);
            }
            if(!out.settlements.isEmpty())settlementMark(out,id,out.settlements.lastKey());
            }catch(Exception e){out.fundingUnavailable=true;out.settlements.clear();}
        }else{
            JSONObject o=new JSONArray(Market.get(Market.QUOTE+"trades?symbol="+symbol+"&limit=1")).getJSONObject(0);
            out=new Price(symbol,market,o.getDouble("p"),o.getLong("t"));
        }
        if(!out.fresh(System.currentTimeMillis()))throw new IOException("Stale price");
        return out;
    }
    static Indicators.Result technical(String raw,String market,String frame)throws Exception{
        String s=symbol(raw);
        if(!exists(s,market))throw new IOException("Market not available");
        return Market.technical(PaperSignal.FUTURES.equals(market)?contract(s):s,frame);
    }
    static void checkBook(String symbol)throws Exception{
        JSONObject b=new JSONArray(Market.get(Market.QUOTE+"ticker/bookTicker?symbol="+symbol)).getJSONObject(0);
        double ask=b.getDouble("a"),bid=b.getDouble("b");
        if(!symbol.equals(b.getString("s"))||Math.abs(b.getLong("t")-Market.now())>120000||
            !(ask>=bid&&bid>0&&ask/bid<=1.005&&b.getDouble("bq")>0&&b.getDouble("aq")>0))
            throw new IllegalArgumentException("اختلاف خرید و فروش زیاد یا سفارش‌ها نامعتبر است");
    }
}
