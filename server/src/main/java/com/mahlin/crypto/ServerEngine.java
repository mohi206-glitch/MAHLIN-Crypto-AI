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
    }
    static final class Live implements Feed {
        public List<String> universe() throws Exception {return SpotScan.universe();}
        public List<String> universe(String market)throws Exception{
            List<String> all=universe();
            if(PaperSignal.SPOT.equals(market))return all;
            List<String> contracts=new ArrayList<>();
            for(String s:all)if(PaperMarket.leverageLimit(s)>0)contracts.add(s);
            return contracts;
        }
        public PaperSignal.Plan plan(String symbol,String market,int leverage) throws Exception {return SpotScan.analyze(symbol,market,leverage);}
        public PaperMarket.Price quote(String symbol,String market) throws Exception {return PaperMarket.quote(symbol,market);}
    }
    final ServerStore store;
    final Feed feed;
    private final ScheduledExecutorService workers=Executors.newScheduledThreadPool(3);
    private final AtomicBoolean marking=new AtomicBoolean(), scanning=new AtomicBoolean();
    private final ExecutorService analysts=Executors.newFixedThreadPool(3);
    private String catalogMarket="";
    private List<String> universe=List.of();
    private long catalogAt;
    private volatile String scanError="",quoteError="";
    ServerEngine(ServerStore s,Feed f){store=s;feed=f;desk=new ServerDesk(this);}
    final ServerDesk desk;
    void launch(){
        workers.scheduleWithFixedDelay(desk::poll,0,30,TimeUnit.SECONDS);
        workers.scheduleWithFixedDelay(this::markSafely,0,5,TimeUnit.SECONDS);
        workers.scheduleWithFixedDelay(this::scanSafely,0,3,TimeUnit.SECONDS);
    }
    boolean expired(PaperLedger.Account a,long now){return a.auto&&now>=a.autoUntil;}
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
    private volatile String phase="";
    private volatile long phaseGeneration=-1;
    String phase(long generation){return generation==phaseGeneration?phase:"";}
    void scanSafely(){
        if(!scanning.compareAndSet(false,true))return;
        try{scan();scanError="";}catch(Exception e){String reason="دریافت بازار یا ذخیره ناموفق: "+diagnostic(e);if(!reason.equals(scanError))System.err.println("Market scan: "+diagnostic(e));scanError=reason;}finally{phase="";scanning.set(false);}
    }
    String quoteError(){return quoteError;}
    String scanError(){return scanError;}
    void mark(){
        ServerStore.State before=store.snapshot();
        long now=System.currentTimeMillis();
        if(before.account.open.isEmpty()&&!expired(before.account,now))return;
        int good=0,bad=0,exits=0;String cause="";
        for(PaperLedger.Position p:before.account.open){
            try{
                PaperMarket.Price q=feed.quote(p.symbol,p.market);
                if(!q.fresh(System.currentTimeMillis()))throw new IllegalArgumentException("Stale quote");
                exits+=store.transact(s->PaperLedger.mark(s.account,q,System.currentTimeMillis()));good++;
            }catch(Exception e){bad++;cause=p.symbol+" "+diagnostic(e);}
        }
        final String status="قیمت معتبر "+good+" | خطا "+bad+" | خروج "+exits+" "+cause;
        store.transact(s->{long t=System.currentTimeMillis();if(expired(s.account,t)){s.account.auto=false;s.generation++;}
            PaperLedger.rollDay(s.account,t);s.lastQuote=t;s.quoteStatus=status;return null;});
    }
    void scan() throws Exception {
        ServerStore.State start=store.snapshot();
        if(expired(start.account,System.currentTimeMillis())){
            store.transact(s->{if(expired(s.account,System.currentTimeMillis())){s.account.auto=false;s.generation++;}return null;});return;
        }
        if(!start.account.auto&&start.manualRemaining<=0)return;
        long now=System.currentTimeMillis();
        phaseGeneration=start.generation;phase="دریافت فهرست بازارها";
        if(!catalogMarket.equals(start.account.autoMarket)||universe.isEmpty()||now-catalogAt>600000){
            List<String> active=new ArrayList<>(new LinkedHashSet<>(feed.universe(start.account.autoMarket)));
            // Keep stable order so a red-week preference within each batch never starves other symbols.
            Collections.sort(active);
            if(active.isEmpty())throw new IllegalStateException("Empty catalog");
            universe=List.copyOf(active);catalogAt=now;catalogMarket=start.account.autoMarket;
        }
        int offset=Math.floorMod(start.account.scanOffset,universe.size());
        int count=Math.min(Math.min(3,universe.size()),start.account.auto?3:start.manualRemaining);
        ArrayList<String> batch=new ArrayList<>();
        Map<String,Future<PaperSignal.Plan>> pending=new LinkedHashMap<>();
        phase="تحلیل هم‌زمان "+start.account.autoMarket;
        for(int i=0;i<count;i++){
            String symbol=universe.get((offset+i)%universe.size());batch.add(symbol);
            pending.put(symbol,analysts.submit(()->feed.plan(symbol,start.account.autoMarket,start.account.autoLeverage)));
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
            if(Thread.currentThread().isInterrupted()||store.snapshot().generation!=start.generation)return;
            String symbol=plan.symbol;
            try{
                if(!start.account.auto||!plan.eligible()||start.account.autoConfirm&&!plan.aligned)continue;
                ServerStore.State current=store.snapshot();
                if(!current.account.auto||current.generation!=start.generation||current.account.open.size()>=3||
                   !PaperLedger.autoBlock(current.account,System.currentTimeMillis()).isEmpty())continue;
                PaperMarket.Price price=feed.quote(symbol,start.account.autoMarket);
                if(store.transact(s->{
                    PaperLedger.Account a=s.account;long t=System.currentTimeMillis();
                    if(s.generation!=start.generation||!a.auto||t>=a.autoUntil||a.open.size()>=3||
                       !PaperLedger.autoBlock(a,t).isEmpty())return false;
                    try{PaperLedger.open(a,plan,price,a.autoMargin,a.autoRiskPercent,"AUTO",a.autoManaged,t);a.autoPause="";return true;}
                    catch(IllegalArgumentException e){a.autoPause=e.getMessage();return false;}
                }))opened++;
            }catch(Exception e){failed++;lastFailure=diagnostic(e);}
        }
        final String details=failed>0?" | "+lastFailure:"";
        final int errors=failed,entries=opened,total=universe.size(),next=(offset+count)%total;
        store.transact(s->{
            if(s.generation!=start.generation)return null;
            s.account.scanOffset=next;s.total=total;s.scanned+=count;s.failures+=errors;s.lastScan=System.currentTimeMillis();
            if(!s.account.auto)s.manualRemaining=Math.max(0,s.manualRemaining-count);
            for(PaperSignal.Plan p:results){s.opportunities.removeIf(old->old.symbol.equals(p.symbol)&&old.market.equals(p.market));s.opportunities.add(p);}
            s.opportunities.removeIf(p->!p.fresh(s.lastScan));
            s.opportunities.sort(Comparator.<PaperSignal.Plan>comparingInt(p->p.eligible()?1:0).reversed().thenComparing(Comparator.comparingInt((PaperSignal.Plan p)->p.rank).reversed()));
            while(s.opportunities.size()>100)s.opportunities.remove(s.opportunities.size()-1);
            s.scanStatus=(!s.account.auto&&s.manualRemaining==0?"پایان اسکن دستی • ":"")+"آخرین گروه: بررسی "+count+" | خطا "+errors+" | ورود مجازی "+entries+details;return null;
        });
    }
    void configure(String market,int lev,double margin,double risk,boolean confirm,boolean managed,int hours,boolean auto){
        if(!List.of(PaperSignal.SPOT,PaperSignal.FUTURES).contains(market)||lev<0||lev>5||!Double.isFinite(margin)||margin<10||margin>1000||
           !Double.isFinite(risk)||risk<0||risk>1||!List.of(0,2,8,24).contains(hours))throw new IllegalArgumentException("تنظیمات نامعتبر");
        store.transact(s->{
            if(!auto&&s.manualRemaining>0)throw new IllegalArgumentException("اسکن دستی در حال اجراست");
            if(s.account.auto)throw new IllegalArgumentException("ابتدا ورود خودکار را متوقف کنید");
            s.generation++;s.account.autoMarket=market;s.account.autoLeverage=market.equals(PaperSignal.SPOT)?1:lev;
            s.account.autoMargin=margin;s.account.autoRiskPercent=risk;s.account.autoConfirm=confirm;s.account.autoManaged=managed;
            s.account.auto=auto;s.account.autoUntil=auto?(hours==0?Long.MAX_VALUE:System.currentTimeMillis()+hours*3600000L):0;
            s.durationHours=hours;s.lastScan=0;s.scanStarted=System.currentTimeMillis();s.total=0;
            s.account.autoPause="";s.manualRemaining=auto?0:15;s.scanned=0;s.failures=0;s.opportunities.clear();
            s.scanStatus=auto?"ورود خودکار فعال شد":"اسکن دستی ۱۵ بازار؛ بدون ورود";return null;
        });
    }
    void stop(){scanError="";store.transact(s->{s.generation++;s.account.auto=false;s.manualRemaining=0;s.scanStatus="ورود و اسکن متوقف شد؛ پایش پوزیشن‌ها ادامه دارد";return null;});}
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
            return null;
        });
    }
    void closePosition(String id) throws Exception {
        PaperLedger.Position p=PaperLedger.find(store.snapshot().account,id);
        PaperMarket.Price price=feed.quote(p.symbol,p.market);
        store.transact(s->PaperLedger.close(s.account,id,price,"خروج دستی",System.currentTimeMillis()));
    }
    @Override public void close(){workers.shutdownNow();analysts.shutdownNow();}
}

