package com.mahlin.crypto;
import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;
public class BinanceParserTest {
    @Test public void oversizedExchangeInfoSkipsPermissionMetadata() throws Exception {
        // Deliberately exceeds the old 16 MB network limit.
        StringBuilder json=new StringBuilder("{\"symbols\":[{\"symbol\":\"BTCUSDT\",\"baseAsset\":\"BTC\",\"quoteAsset\":\"USDT\",\"status\":\"TRADING\",\"isSpotTradingAllowed\":true,\"permissionSets\":[");
        for(int i=0;i<2000000;i++){if(i>0)json.append(',');json.append("\"GROUP123\"");}
        json.append("]},{\"symbol\":\"ETHBTC\",\"baseAsset\":\"ETH\",\"quoteAsset\":\"BTC\",\"status\":\"TRADING\",\"isSpotTradingAllowed\":true},{\"symbol\":\"SOLUSDT\",\"baseAsset\":\"SOL\",\"quoteAsset\":\"USDT\",\"status\":\"HALT\",\"isSpotTradingAllowed\":true}]}");
        assertTrue(json.length()>16000000);
        Map<String,String> active=BinanceParser.active(new StringReader(json.toString()));
        assertEquals(Collections.singletonMap("BTCUSDT","BTC"),active);
    }
    @Test public void miniTickerComputesChangeAndFilters() throws Exception {
        String j="[{\"symbol\":\"BTCUSDT\",\"lastPrice\":\"105\",\"openPrice\":\"100\",\"quoteVolume\":\"1000\"},{\"symbol\":\"ETHBTC\",\"lastPrice\":\"4\",\"openPrice\":\"5\",\"quoteVolume\":\"20\"}]";
        List<BinanceParser.Ticker> a=BinanceParser.tickers(new StringReader(j),Collections.singletonMap("BTCUSDT","BTC"));
        assertEquals(1,a.size());assertEquals(5,a.get(0).change,.0001);assertEquals(1000,a.get(0).volume,0);
    }
    @Test public void tickerTimestampAndCountRetained() throws Exception {
        String j="[{\"symbol\":\"BTCUSDT\",\"lastPrice\":\"101\",\"openPrice\":\"100\",\"quoteVolume\":\"500\",\"closeTime\":12345,\"count\":42}]";
        BinanceParser.Ticker t=BinanceParser.tickers(new StringReader(j),Collections.singletonMap("BTCUSDT","BTC")).get(0);
        assertEquals(12345,t.closeTime);assertEquals(42,t.count);
    }
    @Test public void fullTickerRetainsProvidedChange() throws Exception {
        String j="[{\"symbol\":\"BTCUSDT\",\"lastPrice\":\"90\",\"priceChangePercent\":\"-10\",\"quoteVolume\":\"500\"}]";
        assertEquals(-10,BinanceParser.tickers(new StringReader(j),Collections.singletonMap("BTCUSDT","BTC")).get(0).change,0);
    }
}

