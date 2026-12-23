package com.mahlin.crypto;

import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.io.IOException;

public class RobotChallenge {
 static final class Pool implements AutoCloseable {
   final ExecutorService service=Executors.newFixedThreadPool(2);
   <T> Future<T> submit(Callable<T> task){return service.submit(task);}
   public void close(){service.shutdownNow();}
 }
 @org.junit.Test public void regressionSuite(){pass=fail=0;mainTests();org.junit.Assert.assertEquals("Challenge failures",0,fail);}

 static int pass,fail; static final long NOW=System.currentTimeMillis();
 interface Trial {void run() throws Exception;}
 static void test(String name, Trial t){try{t.run();pass++;System.out.println("PASS | "+name);}catch(Throwable e){fail++;System.out.println("FAIL | "+name+" | "+e.getClass().getSimpleName()+": "+e.getMessage());}}
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static void eq(double a,double b){check(Math.abs(a-b)<1e-8,"expected "+b+", got "+a);}
 static void reject(Trial t)throws Exception {try{t.run();}catch(IllegalArgumentException ex){return;}throw new AssertionError("entry/action accepted");}
 static PaperSignal.Plan plan(String market,String side,String symbol,int lev,long now){
  var p=new PaperSignal.Plan();p.market=market;p.side=side;p.symbol=symbol;p.leverage=lev;p.frame="1h";p.candleTime=now-1000;p.expires=now+3600000;p.entry=100;p.low=99;p.high=101;p.stop="LONG".equals(side)?98:102;p.target="LONG".equals(side)?105:95;p.atr=1.25;p.reason="test";p.redWeek=true;p.rank=50;p.aligned=true;return p;
 }
 static PaperMarket.Price q(String market,String symbol,double px,long time){return new PaperMarket.Price(symbol,market,px,time);}
 static PaperLedger.Position open(PaperLedger.Account a,String m,String side,String s,int lev,boolean managed,long t){
  return PaperLedger.open(a,plan(m,side,s,lev,t),q(m,s,100,t),10,0,"AUTO",managed,t);
 }
 static PaperLedger.Account fund(){return new PaperLedger.Account();}
 static double equityAt(PaperLedger.Account a){return a.equity();}
 static final String SP="SPOT",FU="FUTURES",BTC="BTCUSDT";
 static PaperLedger.Account seed(String m,String side,int lev,boolean managed){var a=fund();open(a,m,side,BTC,lev,managed,NOW);return a;}
 static class Feed implements ServerEngine.Feed {
  volatile boolean down=false,priceDown=false,stale=false;
  volatile long t=NOW;volatile CountDownLatch arrived,release;
  public List<String> universe() {return List.of("BTCUSDT","ETHUSDT","SOLUSDT","XRPUSDT","DOGEUSDT","ADAUSDT");}
  public PaperSignal.Plan plan(String s,String m,int lev)throws Exception{
   if(down)throw new IOException("injected analysis outage");
   if(arrived!=null){arrived.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IOException("test timeout");}
   return RobotChallenge.plan(m,"LONG",s,Math.max(1,lev),System.currentTimeMillis());
  }
  public PaperMarket.Price quote(String s,String m)throws Exception{
   if(priceDown)throw new IOException("injected quote outage");
   long n=System.currentTimeMillis();return q(m,s,100,stale?n-130000:n);
  }
 }
 static Path dir()throws IOException{return Files.createTempDirectory("mahlin-challenge-");}
 static void conf(ServerEngine e,String m,boolean auto){e.configure(m,m.equals(SP)?1:2,10,0,false,false,2,auto);}
 static void mainTests(){
 test("SPOT refuses SHORT",()->{var a=fund();reject(()->open(a,SP,"SHORT",BTC,1,false,NOW));eq(a.cash,200);});
 test("SPOT refuses leverage 2",()->{var a=fund();reject(()->open(a,SP,"LONG",BTC,2,false,NOW));eq(a.cash,200);});
 test("FUTURES refuses above contract cap",()->{var a=fund();var px=q(FU,BTC,100,NOW);px.maxLev=2;reject(()->PaperLedger.open(a,plan(FU,"SHORT",BTC,5,NOW),px,10,0,"AUTO",false,NOW));});
 test("stale 11-second price rejected for entry",()->reject(()->PaperLedger.open(fund(),plan(SP,"LONG",BTC,1,NOW),q(SP,BTC,100,NOW-11000),10,0,"AUTO",false,NOW)));
 test("out-of-zone price rejected",()->reject(()->PaperLedger.open(fund(),plan(SP,"LONG",BTC,1,NOW),q(SP,BTC,102,NOW),10,0,"AUTO",false,NOW)));
 test("expired signal rejected",()->{var p=plan(SP,"LONG",BTC,1,NOW);p.expires=NOW-1;reject(()->PaperLedger.open(fund(),p,q(SP,BTC,100,NOW),10,0,"AUTO",false,NOW));});
 test("NaN quote rejected",()->reject(()->PaperLedger.open(fund(),plan(SP,"LONG",BTC,1,NOW),q(SP,BTC,Double.NaN,NOW),10,0,"AUTO",false,NOW)));
 test("invalid stop or unfavorable reward rejected",()->{var p=plan(FU,"SHORT",BTC,2,NOW);p.target=99.99;reject(()->PaperLedger.open(fund(),p,q(FU,BTC,100,NOW),10,0,"AUTO",false,NOW));});
 test("same market and symbol never duplicated",()->{var a=seed(SP,"LONG",1,false);reject(()->open(a,SP,"LONG",BTC,1,false,NOW+1));check(a.open.size()==1,"duplicate");});
 test("used signal cannot reopen after close",()->{var a=seed(SP,"LONG",1,false);PaperLedger.close(a,a.open.get(0).id,q(SP,BTC,105,NOW+1),"close",NOW+1);reject(()->open(a,SP,"LONG",BTC,1,false,NOW));});
 for(String m:List.of(SP,FU))for(String side:m.equals(SP)?List.of("LONG"):List.of("LONG","SHORT")){
  int lev=m.equals(SP)?1:3;boolean longSide=side.equals("LONG");double stop=longSide?98:102,target=longSide?105:95;
  test(m+" "+side+" exact stop and accounting",()->{var a=seed(m,side,lev,false);var p=a.open.get(0);double expected=p.netAt(stop);eq(PaperLedger.mark(a,q(m,BTC,stop,NOW+1),NOW+1),1);eq(a.cash,200+expected);eq(a.history.get(0).pnl,expected);check(a.open.isEmpty(),"position still open");});
  test(m+" "+side+" target and accounting",()->{var a=seed(m,side,lev,false);var p=a.open.get(0);double expected=p.netAt(target);eq(PaperLedger.mark(a,q(m,BTC,target,NOW+1),NOW+1),1);eq(a.cash,200+expected);});
  test(m+" "+side+" partial close then full equals direct close",()->{var a=seed(m,side,lev,false);var p=a.open.get(0);double px=longSide?103:97;double expect=p.netAt(px);PaperLedger.closeFraction(a,p.id,q(m,BTC,px,NOW+1),.25,"part",NOW+1);eq(PaperLedger.close(a,p.id,q(m,BTC,px,NOW+2),"full",NOW+2).qty,p.qty);eq(a.cash,200+expect);eq(a.realized(),expect);});
  test(m+" "+side+" break-even and trailing never loosen",()->{var a=seed(m,side,lev,true);var p=a.open.get(0);double old=p.stop;PaperLedger.mark(a,q(m,BTC,longSide?103:97,NOW+1),NOW+1);check(a.open.size()==1&&p.firstTaken,"partial not taken");check(p.direction()*(p.stop-old)>0,"stop did not tighten");check(p.risk()<1e-8,"remaining modeled risk not covered");double be=p.stop;PaperLedger.mark(a,q(m,BTC,longSide?104:96,NOW+2),NOW+2);check(p.direction()*(p.stop-be)>=0,"stop loosened");});
 }
 test("FUTURES catastrophic gap caps loss to isolated margin plus entry fee",()->{var a=seed(FU,"LONG",5,false);double fee=a.open.get(0).openFee;PaperLedger.mark(a,q(FU,BTC,10,NOW+1),NOW+1);eq(a.cash,200-10-fee);check(a.open.isEmpty(),"not liquidated");});
 test("stop loss is a sampled trigger, gap can exceed estimated stop risk",()->{var a=seed(FU,"LONG",5,false);double risk=a.open.get(0).risk();PaperLedger.mark(a,q(FU,BTC,70,NOW+1),NOW+1);double loss=-a.history.get(0).pnl;System.out.printf(Locale.US,"DETAIL | gap planned loss %.6f actual loss %.6f ratio %.2f%n",risk,loss,loss/risk);check(loss>risk&&loss<=10.05+1e-8,"gap must be realistic and bounded by isolated margin");});
 test("stale quote does not move or close position",()->{var a=seed(FU,"LONG",3,false);eq(PaperLedger.mark(a,q(FU,BTC,10,NOW-121000),NOW+1000),0);eq(a.open.get(0).lastPrice,100);});
 test("wrong market quote cannot close matching symbol",()->{var a=seed(FU,"LONG",3,false);eq(PaperLedger.mark(a,q(SP,BTC,10,NOW+1),NOW+1),0);check(a.open.size()==1,"wrong market closed");});
 test("duplicate funding settlement charged once",()->{var a=seed(FU,"LONG",3,false);var p=a.open.get(0);var px=q(FU,BTC,100,NOW+1000);px.settlements.put(NOW+500,.001);PaperLedger.mark(a,px,NOW+1000);double f=p.funding;PaperLedger.mark(a,px,NOW+1500);eq(p.funding,f);check(f>0,"funding not charged");});
 test("funding uses settlement price rather than current quote",()->{var a=seed(FU,"LONG",3,false);var b=seed(FU,"LONG",3,false);var p=q(FU,BTC,100,NOW+1000);var r=q(FU,BTC,104,NOW+1000);p.settlements.put(NOW+500,.001);r.settlements.put(NOW+500,.001);PaperLedger.mark(a,p,NOW+1000);PaperLedger.mark(b,r,NOW+1000);eq(b.open.get(0).funding,a.open.get(0).funding);});
 test("future-dated quote cannot poison subsequent valid updates",()->{var a=seed(FU,"LONG",3,false);PaperLedger.mark(a,q(FU,BTC,100,NOW+59000),NOW);PaperLedger.mark(a,q(FU,BTC,90,NOW+1000),NOW+1000);check(a.open.isEmpty(),"future timestamp prevented valid stop");});
 test("funding history missing older settlement cannot silently be skipped",()->{var a=seed(FU,"LONG",3,false);var x=q(FU,BTC,100,NOW+2000);x.settlements.put(NOW+1500,.001);PaperLedger.mark(a,x,NOW+2000);double before=a.open.get(0).funding;var y=q(FU,BTC,100,NOW+3000);y.settlements.put(NOW+500,.001);y.settlements.put(NOW+1500,.001);PaperLedger.mark(a,y,NOW+3000);check(a.open.get(0).funding>before,"late settlement skipped");});
 test("daily loss budget blocks entries",()->{var a=fund();PaperLedger.rollDay(a,NOW);a.dayLoss=4;reject(()->open(a,SP,"LONG",BTC,1,false,NOW));});
 test("portfolio floor blocks entries",()->{var a=fund();a.cash=159;reject(()->open(a,SP,"LONG",BTC,1,false,NOW));});
 test("older open price blocks ALL auto entries",()->{var a=seed(FU,"LONG",3,false);reject(()->open(a,SP,"LONG","ETHUSDT",1,false,NOW+121000));});
 test("loss streak of three triggers pause even if below daily loss budget",()->{var a=fund();for(int i=0;i<3;i++){long n=NOW+i*100;var p=open(a,SP,"LONG","X"+i+"USDT",1,false,n);PaperLedger.mark(a,q(SP,p.symbol,98,n+1),n+1);}check(!PaperLedger.marketBlock(a,SP,NOW+400).isEmpty()&&PaperLedger.marketBlock(a,FU,NOW+400).isEmpty(),"three losses allowed; dayLoss="+a.dayLoss);});
 test("backtest enforces live automatic daily loss gate",()->{var a=fund();PaperLedger.rollDay(a,NOW);a.dayLoss=4;reject(()->PaperLedger.open(a,plan(SP,"LONG",BTC,1,NOW),q(SP,BTC,100,NOW),10,0,"BACKTEST",false,NOW));});
 test("manual scan completes with zero opens",()->{try(var s=new ServerStore(dir());var e=new ServerEngine(s,new Feed())){conf(e,SP,false);for(int i=0;i<5;i++)e.spot.scan();var v=s.snapshot();eq(v.spot.scanned,6);check(v.account.open.isEmpty(),"manual scan opened");}});
 test("manual scan counts distinct markets in small universe",()->{var f=new Feed(){public List<String> universe(){return List.of(BTC,"ETHUSDT");}};try(var s=new ServerStore(dir());var e=new ServerEngine(s,f)){conf(e,SP,false);for(int i=0;i<8;i++)e.spot.scan();var v=s.snapshot().spot;check(v.scanned<=2,"only 2 markets, scanned count="+v.scanned+", distinct results="+v.opportunities.size());}});
 test("simultaneous bots share risk, cash and max position limits",()->{try(var s=new ServerStore(dir());var e=new ServerEngine(s,new Feed())){conf(e,SP,true);conf(e,FU,true);try(var exec=new Pool()){var a=exec.submit(()->{e.spot.scan();return null;});var b=exec.submit(()->{e.futures.scan();return null;});a.get();b.get();}var a=s.snapshot().account;check(a.open.size()<=5&&a.open.size()>0,"bad positions count="+a.open.size());check(a.open.stream().filter(p->SP.equals(p.market)).count()<=3&&a.open.stream().filter(p->FU.equals(p.market)).count()<=3,"per-market cap");double locked=a.open.stream().mapToDouble(p->p.margin+p.openFee).sum();eq(a.cash+locked,200);check(a.openRisk()<=a.dayStart*.02+1e-8,"budget exceeded");System.out.println("DETAIL | concurrent positions="+a.open.size()+", open risk="+a.openRisk()+", cash="+a.cash);}});
 test("wallet isolation hard constraint",()->{var a=fund();for(int i=0;i<3;i++){long n=NOW+i;PaperLedger.open(a,plan(SP,"LONG","X"+i+"USDT",1,n),q(SP,"X"+i+"USDT",100,n),10,0,"MANUAL",false,n);}eq(a.free(FU),100);double spent=200-a.cash;check(spent<=100,"spot consumed futures wallet");reject(()->PaperLedger.open(a,plan(SP,"LONG","X4USDT",1,NOW+10),q(SP,"X4USDT",100,NOW+10),45,0,"MANUAL",false,NOW+10));});
 test("stop while analysis in flight prevents late open",()->{var f=new Feed();f.arrived=new CountDownLatch(1);f.release=new CountDownLatch(1);try(var s=new ServerStore(dir());var e=new ServerEngine(s,f);var ex=new Pool()){conf(e,SP,true);var run=ex.submit(()->{e.spot.scan();return null;});check(f.arrived.await(3,TimeUnit.SECONDS),"analysis never started");e.spot.stop();f.release.countDown();run.get(5,TimeUnit.SECONDS);check(s.snapshot().account.open.isEmpty(),"late open");}});
 test("failed analysis creates no orders; recovery resumes",()->{var f=new Feed();try(var s=new ServerStore(dir());var e=new ServerEngine(s,f)){conf(e,SP,true);f.down=true;e.spot.scan();check(s.snapshot().account.open.isEmpty(),"opened during outage");eq(s.snapshot().spot.failures,3);f.down=false;e.spot.scan();check(s.snapshot().account.open.size()>0,"did not resume");}});
 test("failed quote creates no orders",()->{var f=new Feed();f.priceDown=true;try(var s=new ServerStore(dir());var e=new ServerEngine(s,f)){conf(e,FU,true);e.futures.scan();check(s.snapshot().account.open.isEmpty(),"opened without price");}});
 test("price outage of existing position blocks new opens immediately",()->{var f=new Feed();try(var s=new ServerStore(dir());var e=new ServerEngine(s,f)){conf(e,SP,true);e.spot.scan();e.spot.stop();conf(e,FU,true);f.priceDown=true;e.mark();f.priceDown=false;e.futures.scan();check(s.snapshot().account.open.stream().noneMatch(p->FU.equals(p.market)),"futures opened immediately after an unresolved spot quote error");}});
 test("expired bot does not open",()->{try(var s=new ServerStore(dir());var e=new ServerEngine(s,new Feed())){conf(e,FU,true);s.transact(v->{v.futures.autoUntil=System.currentTimeMillis()-1;return null;});e.futures.scan();check(!s.snapshot().futures.auto&&s.snapshot().account.open.isEmpty(),"expired robot opened");}});
 test("reopen store preserves positions and bot state",()->{Path p=dir();double cash;try(var s=new ServerStore(p);var e=new ServerEngine(s,new Feed())){conf(e,SP,true);e.spot.scan();cash=s.snapshot().account.cash;}try(var s=new ServerStore(p)){eq(s.snapshot().account.cash,cash);check(s.snapshot().spot.auto&&s.snapshot().account.open.size()==3,"state lost");}});
 test("failed persistence rolls transaction back",()->{Path p=dir();try(var s=new ServerStore(p)){Files.createDirectory(p.resolve("ledger.tmp"));try{s.transact(v->{v.account.cash=123;return null;});throw new AssertionError("write accepted");}catch(java.io.UncheckedIOException expected){}eq(s.snapshot().account.cash,200);Files.delete(p.resolve("ledger.tmp"));}try(var s=new ServerStore(p)){eq(s.snapshot().account.cash,200);}});
 test("manual entry also respects remaining daily risk budget",()->{
  var a=fund();PaperLedger.rollDay(a,NOW);a.dayLoss=3.95;check(PaperLedger.autoBlock(a,NOW).isEmpty(),"test setup gate already closed");
  reject(()->PaperLedger.open(a,plan(SP,"LONG",BTC,1,NOW),q(SP,BTC,100,NOW),10,0,"MANUAL",false,NOW));
 });
 test("live manual endpoint respects remaining daily budget",()->{
  var f=new Feed();try(var store=new ServerStore(dir());var engine=new ServerEngine(store,f)){
   store.transact(v->{PaperLedger.rollDay(v.account,System.currentTimeMillis());v.account.dayLoss=3.95;return null;});
   var input=new com.google.gson.JsonObject();input.addProperty("symbol",BTC);input.addProperty("market",SP);input.addProperty("leverage",1);input.addProperty("margin",10);input.addProperty("risk",0);input.addProperty("managed",false);
   var p=(PaperSignal.Plan)engine.desk.manual(input,false);input.addProperty("signal",p.id());input.addProperty("expectedLev",1);
   // freeze plan timestamp for preview/execute equivalence
   var fixed=new Feed(){public PaperSignal.Plan plan(String symbol,String market,int lev){return p;}};
   try(var same=new ServerEngine(store,fixed)){reject(()->same.desk.manual(input,true));}
  }
 });
 test("partial close request with old quantity cannot execute twice",()->{
  try(var store=new ServerStore(dir());var engine=new ServerEngine(store,new Feed())){
   var p=store.transact(v->open(v.account,FU,"LONG",BTC,2,false,System.currentTimeMillis()));
   double qty=p.qty;engine.manage(p.id,25,qty);reject(()->engine.manage(p.id,25,qty));eq(store.snapshot().account.open.get(0).qty,qty*.75);
  }
 });
 test("twenty concurrent rounds keep funds and total risk atomic",()->{
  try(var store=new ServerStore(dir());var engine=new ServerEngine(store,new Feed());var executor=new Pool()){
   conf(engine,SP,true);conf(engine,FU,true);
   for(int i=0;i<20;i++){
    var s=executor.submit(()->{engine.spot.scan();return null;});var f=executor.submit(()->{engine.futures.scan();return null;});s.get();f.get();
    var a=store.snapshot().account;check(a.open.size()<=5&&a.open.size()>0,"bad position count");eq(a.cash+a.open.stream().mapToDouble(p->p.margin+p.openFee).sum(),200);
    check(a.openRisk()<=a.dayStart*.02+1e-8,"combined risk overflow");check(a.open.stream().map(p->p.key()).distinct().count()==a.open.size(),"duplicate key");
   }
   var state=store.snapshot();eq(state.spot.scanned,60);eq(state.futures.scanned,60);System.out.println("DETAIL | concurrent stress 20 rounds, 120 symbol analyses, positions="+state.account.open.size());
  }
 });
 test("concurrent stops of one robot cannot disable other robot",()->{
  try(var store=new ServerStore(dir());var engine=new ServerEngine(store,new Feed())){
   conf(engine,SP,true);conf(engine,FU,true);engine.spot.stop();check(store.snapshot().futures.auto&&!store.snapshot().spot.auto,"not independent");engine.futures.scan();check(store.snapshot().account.open.stream().allMatch(p->FU.equals(p.market)),"wrong market");
  }
 });
 test("gap across stop at candle opening uses gap price in replay",()->{
  var a=seed(FU,"LONG",5,false);double e=a.open.get(0).netAt(70);PaperBacktest.bar(a,BTC,FU,new Indicators.Candle(70,78,65,75,100,NOW+3600000),NOW+1);eq(a.cash,200+e);
 });
 test("emergency is durable; monitoring continues and resume never arms",()->{
   Path dir=dir();try(var store=new ServerStore(dir);var e=new ServerEngine(store,new Feed())){conf(e,SP,true);conf(e,FU,true);e.spot.scan();e.emergency(true);check(store.snapshot().account.emergency&&!store.snapshot().spot.auto&&!store.snapshot().futures.auto,"emergency failed");reject(()->conf(e,SP,true));e.mark();}
   try(var store=new ServerStore(dir);var e=new ServerEngine(store,new Feed())){check(store.snapshot().account.emergency,"emergency lost");e.emergency(false);check(!store.snapshot().spot.auto&&!store.snapshot().futures.auto,"resume rearmed");}
 });
 test("legacy one-dollar target migrates without wiping balances or positions",()->{
   Path dir=dir();var s=new ServerStore.State();s.schema=3;s.account=seed(FU,"LONG",2,false);var old=s.account.open.get(0);old.technicalTarget=false;old.target=106;
   Files.writeString(dir.resolve("ledger.json"),ServerStore.JSON.toJson(s));
   try(var store=new ServerStore(dir)){var a=store.snapshot().account;var p=a.open.get(0);eq(a.cash,s.account.cash);check(p.technicalTarget&&p.target!=106&&p.quoteFailed,"legacy target not replaced");eq(p.target,p.entry+2.2*Math.abs(p.entry-p.initialStop));}
 });
 test("technical target remains constant after funding and partial exit",()->{var a=seed(FU,"LONG",2,false);var p=a.open.get(0);double target=p.target;var q=q(FU,BTC,103,NOW+1000);q.settlements.put(NOW+500,.001);q.settlementPrices.put(NOW+500,101d);PaperLedger.closeFraction(a,p.id,q,.5,"partial",NOW+1000);eq(p.target,target);check(p.banked<1,"test reached legacy target");check(a.open.size()==1,"legacy target exited");});
 test("explicit full scan is unique even across restart",()->{Path dir=dir();try(var store=new ServerStore(dir);var e=new ServerEngine(store,new Feed())){e.configure(SP,1,10,0,false,false,2,false,true);e.spot.scan();eq(store.snapshot().spot.scanned,3);}
   try(var store=new ServerStore(dir);var e=new ServerEngine(store,new Feed())){e.spot.scan();var b=store.snapshot().spot;eq(b.scanned,6);eq(b.manualRemaining,0);eq(b.opportunities.size(),6);check(store.snapshot().account.open.isEmpty(),"scan opened");}
 });
 test("backtest ambiguous candle resolves original stop before target",()->{var a=seed(FU,"LONG",3,false);PaperBacktest.bar(a,BTC,FU,new Indicators.Candle(100,110,90,105,100,NOW+3600000),NOW+1);check(a.open.isEmpty()&&a.history.get(0).pnl<0,"optimistic OHLC order");});
 }
 static Indicators.Candle[] candles(String regime,int seed,int n){
  Random rand=new Random(seed);double px=100;var bars=new Indicators.Candle[n];long t=1700000000000L;
  for(int i=0;i<n;i++){double prev=px;double drift=switch(regime){case "up"->.0014;case "down"->-.0014;case "flat"->.0003*Math.sin(i/15d);case "volatile"->.0003;case "regime-switch"-> i<n/3?.0015:i<2*n/3?-.002:0;case "crash"->i<n/2?.0015:i==n/2?-.4:.0007;default->0;};double sigma=regime.equals("volatile")?.035:.008;double r=drift+sigma*rand.nextGaussian();px=Math.max(.1,prev*Math.exp(r));double range=.002+.003*rand.nextDouble();double hi=Math.max(px,prev)*(1+range),lo=Math.min(px,prev)*(1-range);bars[i]=new Indicators.Candle(prev,hi,lo,px,1000*(.5+rand.nextDouble()),t+i*3600000);}
  return bars;
 }
 static void simulation(){
  System.out.println("SIM | market,regime,managed,runs,entries,rejects,meanNet,positiveRuns,worstNet,meanDD,maxDD");
  for(String m:List.of(SP,FU))for(String regime:List.of("up","down","flat","volatile","regime-switch","crash"))for(boolean managed:new boolean[]{false,true}){
   double sum=0,worst=Double.POSITIVE_INFINITY,dd=0,maxdd=0;int pos=0,entries=0,rejected=0;int runs=16;
   for(int i=0;i<runs;i++){var r=PaperBacktest.simulate(candles(regime,98232+i,450),BTC,m,"1h",managed);sum+=r.net;worst=Math.min(worst,r.net);dd+=r.drawdown;maxdd=Math.max(maxdd,r.drawdown);if(r.net>0)pos++;entries+=r.entries;rejected+=r.rejected;}
   System.out.printf(Locale.US,"SIM | %s,%s,%b,%d,%d,%d,%.5f,%d,%.5f,%.5f,%.5f%n",m,regime,managed,runs,entries,rejected,sum/runs,pos,worst,dd/runs,maxdd);
  }
 }
 public static void main(String[] args){mainTests();System.out.printf("SUMMARY | %d PASS, %d FAIL%n",pass,fail);simulation();if(fail>0)System.exit(1);}
}
