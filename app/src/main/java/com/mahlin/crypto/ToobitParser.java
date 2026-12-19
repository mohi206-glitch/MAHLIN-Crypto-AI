package com.mahlin.crypto;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.util.*;

final class ToobitParser {
    static Map<String,String> active(Reader source) throws IOException {
        Map<String,String> active=new HashMap<>();
        JsonReader r=new JsonReader(source);
        r.beginObject();
        while(r.hasNext()){
            if(!"symbols".equals(r.nextName())){r.skipValue();continue;}
            r.beginArray();
            while(r.hasNext()){
                String symbol="",base="",quote="",status="";boolean spot=true;
                r.beginObject();
                while(r.hasNext()){
                    switch(r.nextName()){
                        case "symbol":symbol=r.nextString();break;
                        case "baseAsset":base=r.nextString();break;
                        case "quoteAsset":quote=r.nextString();break;
                        case "status":status=r.nextString();break;
                        case "isSpotTradingAllowed":spot=r.nextBoolean();break;
                        default:r.skipValue();
                    }
                }
                r.endObject();
                if(spot&&"TRADING".equals(status)&&"USDT".equals(quote)&&!symbol.isEmpty()&&!base.isEmpty()){
                    active.put(symbol,base);
                    if(active.size()>30000)throw new IOException("Too many active symbols");
                }
            }
            r.endArray();
        }
        r.endObject();
        if(r.peek()!=JsonToken.END_DOCUMENT || active.isEmpty())throw new IOException("Invalid or empty exchangeInfo");
        return active;
    }
    static class Ticker {
        final String symbol,base,price; final double change,volume; final long closeTime, count;
        Ticker(String symbol,String base,String price,double change,double volume,long closeTime,long count){
            this.symbol=symbol;this.base=base;this.price=price;this.change=change;this.volume=volume;this.closeTime=closeTime;this.count=count;
        }
    }
    static List<Ticker> tickers(Reader source,Map<String,String> active) throws IOException {
        List<Ticker> list=new ArrayList<>();Set<String> seen=new HashSet<>();
        JsonReader r=new JsonReader(source);r.beginArray();
        while(r.hasNext()){
            String symbol="",id="",price="";double open=Double.NaN,change=Double.NaN,vol=Double.NaN;long closeTime=0,count=-1;
            r.beginObject();
            while(r.hasNext()){
                String name=r.nextName();
                if(r.peek()==JsonToken.NULL){r.nextNull();continue;}
                switch(name){
                    case "si":id=r.nextString();break;
                    case "s":case "symbol":symbol=r.nextString();break;
                    case "c":case "lastPrice":price=r.nextString();break;
                    case "o":case "openPrice":open=number(r.nextString());break;
                    case "priceChangePercent":change=number(r.nextString());break;
                    case "qv":case "quoteVolume":vol=number(r.nextString());break;
                    case "t":case "closeTime":closeTime=r.nextLong();break;
                    case "count":count=r.nextLong();break;
                    default:r.skipValue();
                }
            }
            r.endObject();
            // si is the stable instrument id. s may be an alias of another instrument.
            if(!id.isEmpty())symbol=id;
            String base=active.get(symbol);double last=number(price);
            if(!Double.isFinite(change)&&Double.isFinite(open)&&open>0)change=100*(last/open-1);
            if(base!=null&&Double.isFinite(last)&&last>0&&Double.isFinite(change)&&Double.isFinite(vol)&&vol>=0&&seen.add(symbol))
                list.add(new Ticker(symbol,base,price,change,vol,closeTime,count));
        }
        r.endArray();
        if(r.peek()!=JsonToken.END_DOCUMENT||list.isEmpty())throw new IOException("Invalid or empty ticker response");
        return list;
    }
    private static double number(String s){try{return Double.parseDouble(s);}catch(NumberFormatException e){return Double.NaN;}}
}

