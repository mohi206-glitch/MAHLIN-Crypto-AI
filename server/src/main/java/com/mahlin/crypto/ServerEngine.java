package com.mahlin.crypto;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class ServerEngine implements AutoCloseable {
    interface Feed {
        List<String> universe() throws Exception;
        default List<String> universe(String market)throws Exception{return universe();}
        PaperSignal.Plan plan(String symbol,String market,int leverage) throws Exception;
        PaperMarket.Price quote(String symbol,String market) throws Exception;
        default Indicators.Result technical(String symbol,String market,String frame)throws Exception{throw new UnsupportedOperationException("Technical feed unavailable");}
    }
    static final class Live implements Feed {
        public List<String> universe() throws Exception {return SpotScan.universe();}
        public List<String> universe(String market)throws Exception{
            return PaperSignal.SPOT.equals(market)?universe():PaperMarket.futuresUniverse();
        }
        public PaperSignal.Plan plan(String symbol,String market,int leverage) throws Exception {return SpotScan.analyze(symbol,market,leverage);}
        public PaperMarket.Price quote(String symbol,String market) throws Exception {return PaperMarket.quote(symbol,market);}
        public Indicators.Result technical(String symbol,String market,String frame)throws Exception{return Market.technical(SpotScan.instrument(symbol,market),frame);}
    }
    final ServerStore store;
    final Feed feed;
    private final ScheduledExecutorService workers=Executors.newScheduledThreadPool(4);
    private final AtomicBoolean marking=new AtomicBoolean();
    private final ExecutorService analysts=Executors.newFixedThreadPool(3);
    private volatile String quoteError="";
    final Runner spot=new Runner("SPOT"),futures=new Runner("FUTURES");
    Runner runner(String market){
        return switch(market){case "SPOT"->spot;case "FUTURES"->futures;default->throw new IllegalArgumentException("بازار نامعتبر");};
    }
    ServerEngine(ServerStore s,Feed f){store=s;feed=f;desk=new ServerDesk(this);shadow=new ServerShadow(s,f);}
    final ServerDesk desk;
    final ServerShadow shadow;
    void launch(){
        shadow.launch();
        workers.scheduleWithFixedDelay(desk::poll,0,30,TimeUnit.SECONDS);
        workers.scheduleWithFixedDelay(this::markSafely,0,5,TimeUnit.SECONDS);
        workers.scheduleWithFixedDelay(spot::scanSafely,0,3,TimeUnit.SECONDS);
        workers.scheduleWithFixedDelay(futures::scanSafely,1,3,TimeUnit.SECONDS);
    }
    boolean expired(ServerStore.Bot a,long now){return a.auto&&now>=a.autoUntil;}
    static String diagnostic(Throwable e){
        for(Throwable c=e;c!=null;c=c.getCause()){
            if(c instanceof Market.HttpError h)return "HTTP "+h.status;
            if(c instanceof javax.net.ssl.SSLHandshakeException)return "TLS handshake/certificate";
            if(c instanceof javax.net.ssl.SSLException)return "TLS error";
            if(c instanceof java.net.UnknownHostException)return "DNS lookup failed";
            if(c instanceof java.net.SocketTimeoutException)return "Network timeout";
            if(c instanceof java.net.ConnectException)return "Connection failed";
            if(c instanceof java.io.UncheckedIOException)return "Ledger write failed";
            if("Stale ticker".equals(c.getMessage()))return "Stale ticker";
            if("Invalid or empty ticker response".equals(c.getMessage()))return "Invalid ticker";
            if("Invalid or empty exchangeInfo".equals(c.getMessage()))return "Invalid exchangeInfo";
        }
        return e.getClass().getSimpleName();
    }
    void markSafely(){
        if(!marking.compareAndSet(false,true))return;
        try{mark();quoteError="";}catch(Exception e){quoteError="خطای پایش یا ذخیره: "+diagnostic(e);}finally{marking.set(false);}
    }
    String quoteError(){return quoteError;}

    void mark(){
        ServerStore.State before=store.snapshot();
        long now=System.currentTimeMillis();
        if(before.account.open.isEmpty()&&!expired(before.spot,now)&&!expired(before.futures,now))return;
        int good=0,bad=0,exits=0;String cause="";
        for(PaperLedger.Position p:before.account.open){
            try{
                PaperMarket.Price q=feed.quote(p.symbol,p.market);
                if(!q.fresh(System.currentTimeMillis()))throw new IllegalArgumentException("Stale quote");
                if(!q.key().equals(p.key())||q.time<p.lastTime)throw new IllegalArgumentException("Invalid quote sequence");
                exits+=store.transact(s->PaperLedger.mark(s.account,q,System.currentTimeMillis()));good++;
            }catch(Exception e){bad++;cause=p.symbol+" "+diagnostic(e);
                store.transact(s->{for(var current:s.account.open)if(current.id.equals(p.id))current.quoteFailed=true;return null;});
            }
        }
        final String status="قیمت معتبر "+good+" | خطا "+bad+" | خروج "+exits+" "+cause;
        store.transact(s->{long t=System.currentTimeMillis();for(var bot:List.of(s.spot,s.futures))if(expired(bot,t)){bot.auto=false;bot.generation++;}
            PaperLedger.rollDay(s.account,t);s.lastQuote=t;s.quoteStatus=status;return null;});
    }
    void emergency(boolean enabled){
        store.transact(s->{s.account.emergency=enabled;s.event(enabled?"EMERGENCY":"RESUME","ALL");if(enabled)for(var b:List.of(s.spot,s.futures)){b.auto=false;b.manualRemaining=0;b.generation++;b.scanStatus="توقف اضطراری؛ پایش پوزیشن ادامه دارد";}return null;});if(enabled)shadow.pauseAll();
    }
    void configure(String market,int lev,double margin,double risk,boolean confirm,boolean managed,int hours,boolean auto){
        configure(market,lev,margin,risk,confirm,managed,hours,auto,false);
    }
    void configure(String market,int lev,double margin,double risk,boolean confirm,boolean managed,int hours,boolean auto,boolean all){
        if(!List.of(PaperSignal.SPOT,PaperSignal.FUTURES).contains(market)||lev<0||lev>5||!Double.isFinite(margin)||margin<10||margin>1000||
           !Double.isFinite(risk)||risk<0||risk>1||!List.of(0,2,8,24).contains(hours))throw new IllegalArgumentException("تنظیمات نامعتبر");
        store.transact(state->{var s=state.bot(market);
            if(auto&&state.account.emergency)throw new IllegalArgumentException("ابتدا توقف اضطراری را آزاد کنید");
            if(s.manualRemaining>0)throw new IllegalArgumentException("اسکن دستی در حال اجراست");
            if(s.auto)throw new IllegalArgumentException("ابتدا ورود خودکار را متوقف کنید");
            s.generation++;s.autoMarket=market;s.autoLeverage=market.equals(PaperSignal.SPOT)?1:lev;
            s.autoMargin=margin;s.autoRiskPercent=risk;s.autoConfirm=confirm;s.autoManaged=managed;
            s.auto=auto;s.autoUntil=auto?(hours==0?Long.MAX_VALUE:System.currentTimeMillis()+hours*3600000L):0;
            s.durationHours=hours;s.lastScan=0;s.scanStarted=System.currentTimeMillis();s.total=0;
            state.event(auto?"START":"SCAN",market);s.autoPause="";s.manualRemaining=auto?0:all?Integer.MAX_VALUE:15;s.manualGoal=0;s.manualSymbols.clear();s.scanned=0;s.failures=0;s.opportunities.clear();
            s.scanStatus=auto?"ورود خودکار فعال شد":all?"اسکن کامل؛ بدون ورود":"اسکن دستی حداکثر ۱۵ بازار؛ بدون ورود";return null;
        });
    }
    final class Runner {
        final String market;
        Runner(String market){this.market=market;}
        boolean full(PaperLedger.Account a){
            return a.open.size()>=5||a.open.stream().filter(p->market.equals(p.market)).count()>=3;
        }
        private final AtomicBoolean scanning=new AtomicBoolean();
        private String catalogMarket="";
        private List<String> universe=List.of();
        private long catalogAt;
        private volatile String scanError="";
        String scanError(){return scanError;}
        private volatile String phase="";
        private volatile long phaseGeneration=-1;
        String phase(long generation){return generation==phaseGeneration?phase:"";}
        void scanSafely(){
            if(!scanning.compareAndSet(false,true))return;
            try{scan();scanError="";}catch(Exception e){String reason="دریافت بازار یا ذخیره ناموفق: "+diagnostic(e);if(!reason.equals(scanError))System.err.println("Market scan: "+diagnostic(e));scanError=reason;}finally{phase="";scanning.set(false);}
        }
        void scan() throws Exception {
            var start=store.snapshot().bot(market);
            if(expired(start,System.currentTimeMillis())){
                store.transact(state->{var s=state.bot(market);if(expired(s,System.currentTimeMillis())){s.auto=false;s.generation++;}return null;});return;
            }
            if(!start.auto&&start.manualRemaining<=0)return;
            long now=System.currentTimeMillis();
            phaseGeneration=start.generation;phase="دریافت فهرست بازارها";
            if(!start.auto&&!start.manualSymbols.isEmpty()){ /* resume frozen scan catalog */ }else if(!catalogMarket.equals(start.autoMarket)||universe.isEmpty()||now-catalogAt>600000){
                List<String> active=new ArrayList<>(new LinkedHashSet<>(feed.universe(start.autoMarket)));
                // Keep stable order so a red-week preference within each batch never starves other symbols.
                Collections.sort(active);
                if(active.isEmpty())throw new IllegalStateException("Empty catalog");
                universe=List.copyOf(active);catalogAt=now;catalogMarket=start.autoMarket;
            }
            List<String> active=start.auto||start.manualSymbols.isEmpty()?universe:start.manualSymbols;
            if(!start.auto&&start.manualSymbols.isEmpty()){
                int catalogSize=active.size();int size=Math.min(start.manualRemaining,catalogSize);
                ArrayList<String> frozen=new ArrayList<>();for(int i=0;i<size;i++)frozen.add(active.get(Math.floorMod(start.scanOffset+i,active.size())));
                if(!store.transact(state->{var b=state.bot(market);if(b.generation!=start.generation)return false;b.manualSymbols=frozen;b.total=catalogSize;b.manualGoal=frozen.size();b.manualRemaining=frozen.size();return true;}))return;
                active=frozen;
            }
            int offset=start.auto?Math.floorMod(start.scanOffset,active.size()):start.scanned;
            int goal=start.auto?0:active.size();
            int count=Math.min(Math.min(3,active.size()),start.auto?3:Math.max(0,goal-start.scanned));
            ArrayList<String> batch=new ArrayList<>();
            Map<String,Future<PaperSignal.Plan>> pending=new LinkedHashMap<>();
            phase="تحلیل هم‌زمان "+start.autoMarket;
            for(int i=0;i<count;i++){
                String symbol=active.get((offset+i)%active.size());batch.add(symbol);
                pending.put(symbol,analysts.submit(()->feed.plan(symbol,start.autoMarket,start.autoLeverage)));
            }
            ArrayList<PaperSignal.Plan> results=new ArrayList<>();
            int failed=0,opened=0;String lastFailure="";
            for(String symbol:batch){
                try{results.add(pending.get(symbol).get());}
                catch(InterruptedException ex){Thread.currentThread().interrupt();return;}
                catch(ExecutionException ex){failed++;lastFailure=diagnostic(ex.getCause());}
            }
            results.sort(Comparator.comparing((PaperSignal.Plan p)->!p.redWeek).thenComparingDouble(p->-p.rank));
            for(PaperSignal.Plan plan:results){
                if(Thread.currentThread().isInterrupted()||store.snapshot().bot(market).generation!=start.generation)return;
                if(!market.equals(plan.market)){failed++;lastFailure="Market mismatch";continue;}
                String symbol=plan.symbol;
                try{
                    if(!start.auto||!plan.eligible()||start.autoConfirm&&!plan.aligned)continue;
                    ServerStore.State current=store.snapshot();
                    if(!current.bot(market).auto||current.bot(market).generation!=start.generation||full(current.account)||
                       !PaperLedger.marketBlock(current.account,market,System.currentTimeMillis()).isEmpty())continue;
                    PaperMarket.Price price=feed.quote(symbol,start.autoMarket);
                    if(store.transact(state->{var s=state.bot(market);
                        PaperLedger.Account a=state.account;long t=System.currentTimeMillis();
                        if(s.generation!=start.generation||!s.auto||t>=s.autoUntil||full(a)||
                           !PaperLedger.marketBlock(a,market,t).isEmpty())return false;
                        try{PaperLedger.open(a,plan,price,s.autoMargin,s.autoRiskPercent,"AUTO",s.autoManaged,t);state.event("OPEN",market+":"+plan.symbol);s.autoPause="";return true;}
                        catch(IllegalArgumentException e){s.autoPause=e.getMessage();return false;}
                    }))opened++;
                }catch(Exception e){failed++;lastFailure=diagnostic(e);}
            }
            final String details=failed>0?" | "+lastFailure:"";
            final int errors=failed,entries=opened,total=active.size(),next=(offset+count)%total;
            store.transact(state->{var s=state.bot(market);
                if(s.generation!=start.generation)return null;
                if(s.auto)s.scanOffset=next;s.total=s.auto?total:Math.max(total,s.total);s.scanned+=count;s.failures+=errors;s.lastScan=System.currentTimeMillis();
                if(!s.auto){s.manualGoal=goal;s.manualRemaining=Math.max(0,goal-s.scanned);}
                for(PaperSignal.Plan p:results){s.opportunities.removeIf(old->old.symbol.equals(p.symbol)&&old.market.equals(p.market));s.opportunities.add(p);}
                s.opportunities.removeIf(p->!p.fresh(s.lastScan));
                s.opportunities.sort(Comparator.<PaperSignal.Plan>comparingInt(p->p.eligible()?1:0).reversed().thenComparing(Comparator.comparingInt((PaperSignal.Plan p)->p.rank).reversed()));
                while(s.opportunities.size()>100)s.opportunities.remove(s.opportunities.size()-1);
                s.scanStatus=(!s.auto&&s.manualRemaining==0?"پایان اسکن دستی • ":"")+"آخرین گروه: بررسی "+count+" | خطا "+errors+" | ورود مجازی "+entries+details;return null;
            });
        }
        void stop(){scanError="";store.transact(state->{var s=state.bot(market);state.event("STOP",market);s.generation++;s.auto=false;s.manualRemaining=0;s.scanStatus="ورود و اسکن متوقف شد؛ پایش پوزیشن‌ها ادامه دارد";return null;});}
    }
    void manage(String id,int percent,double qty)throws Exception{
        if(!List.of(0,25,50,75).contains(percent)||!id.matches("P[0-9]{1,19}"))throw new IllegalArgumentException("درخواست نامعتبر");
        PaperLedger.Position p=PaperLedger.find(store.snapshot().account,id);
        PaperMarket.Price quote=feed.quote(p.symbol,p.market);
        store.transact(s->{
            PaperLedger.Position current=PaperLedger.find(s.account,id);
            if(current.qty!=qty)throw new IllegalArgumentException("مقدار پوزیشن تغییر کرده است. دوباره بررسی کنید");
            long now=System.currentTimeMillis();
            if(percent==0)PaperLedger.moveBreakEven(s.account,id,quote,now);
            else PaperLedger.closeFraction(s.account,id,quote,percent/100.0,"خروج دستی "+percent+"٪",now);
            s.event("MANAGE",id);return null;
        });
    }
    void closePosition(String id) throws Exception {
        PaperLedger.Position p=PaperLedger.find(store.snapshot().account,id);
        PaperMarket.Price price=feed.quote(p.symbol,p.market);
        store.transact(s->{var out=PaperLedger.close(s.account,id,price,"خروج دستی",System.currentTimeMillis());s.event("CLOSE",id);return out;});
    }
    @Override public void close(){shadow.close();workers.shutdownNow();analysts.shutdownNow();}
}

