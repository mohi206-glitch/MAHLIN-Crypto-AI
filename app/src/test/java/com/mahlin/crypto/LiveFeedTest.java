package com.mahlin.crypto;
import org.junit.Test;
import static org.junit.Assert.*;
public class LiveFeedTest {
    @Test public void actualPayloads(){
        LiveFeed.Tick s=LiveFeed.decode("{'topic':'realtimes','data':[{'s':'TONUSDT','sn':'GRAMUSDT','c':'0.762','t':1797700219869}]}");
        assertEquals("TONUSDT",s.id);assertEquals(.762,s.price,1e-8);
        assertTrue(s.fresh(s.time+100));assertFalse(s.fresh(s.time+10001));
        LiveFeed.Tick f=LiveFeed.decode("{'topic':'markPrice','data':{'symbolId':'BTC-SWAP-USDT','price':'46991.9','time':1797700222000}}");
        assertEquals("BTC-SWAP-USDT",f.id);assertEquals(46991.9,f.price,1e-6);
        assertNull(LiveFeed.decode("{'topic':'markPrice','data':[]}"));
        assertNull(LiveFeed.decode("{'pong':1}"));
    }
    @Test public void staleEntryIsRejected(){
        long now=PaperTradingTest.NOW;
        PaperMarket.Price q=PaperTradingTest.q("SPOT",100,now-11000);
        assertFalse(q.entryFresh(now));
        assertThrows(IllegalArgumentException.class,()->PaperLedger.open(new PaperLedger.Account(),
            PaperTradingTest.plan(true,"SPOT"),q,10,"AUTO",now));
    }
}
