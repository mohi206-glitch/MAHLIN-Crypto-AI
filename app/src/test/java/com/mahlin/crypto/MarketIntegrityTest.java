package com.mahlin.crypto;
import org.junit.Test;
import static org.junit.Assert.*;
public class MarketIntegrityTest {
    @Test public void quoteFreshnessRejectsMissingOldFutureAndZeroVolume(){
        long now=1000000;
        assertTrue(new Market.Quote("BTCUSDT","BTC","1",1,10,now-30000,10).fresh(now));
        assertFalse(new Market.Quote("BTCUSDT","BTC","1",1,10,0,10).fresh(now));
        assertFalse(new Market.Quote("BTCUSDT","BTC","1",1,10,now-181000,10).fresh(now));
        assertFalse(new Market.Quote("BTCUSDT","BTC","1",1,10,now+61000,10).fresh(now));
        assertFalse(new Market.Quote("BTCUSDT","BTC","1",1,0,now,0).fresh(now));
    }
    @Test public void onlyApprovedHttpsHosts() throws Exception {
        Market.validateEndpoint(Market.TOOBIT+"time");Market.validateEndpoint(Market.TABDEAL+"exchangeInfo");Market.validateEndpoint(Market.QUOTE+"markPrice?symbol=BTCUSDT");
        for(String bad:new String[]{"http://data-api.toobit.vision/api/v3/time","https://data-api.toobit.vision.evil.test/","https://api1.tabdeal.org@evil.test/","https://api1.tabdeal.org:8080/","https://evil.test/",Market.TOOBIT+"order",Market.QUOTE+"order",Market.TABDEAL+"order"}){
            try{Market.validateEndpoint(bad);fail("Unexpected allowed URL "+bad);}catch(java.io.IOException expected){}
        }
    }
    @Test public void watchlistSanitizesAndDeduplicates(){
        assertEquals(java.util.Arrays.asList("BTC","ETH","SOL"),WatchSettings.normalize("btc,ETH, BTC ,SOL,bad/url,"));
    }
}
