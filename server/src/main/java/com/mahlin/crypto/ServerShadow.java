package com.mahlin.crypto;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/** An opt-in laboratory. NO reference to the active Account is given to entry/exit code. */
final class ServerShadow implements AutoCloseable {
    static final String SP="SPOT",FU="FUTURES";
    static final String[] SYMBOLS={"BTCUSDT","ETHUSDT","SOLUSDT"};
    static final int WINDOW=100, MIN_TRADES=20;
    record Spec(String id,String rule,String frame,boolean managed){}
    static List<Spec> specs(String market){
        ArrayList<Spec> p=new ArrayList<>();
        for(String rule:List.of("BASE","I","B","R","S","ALL","BASE_IBS","B_REV","S_REV"))p.add(new Spec(rule+"_1H",rule,"1h",true));
        p.add(new Spec("ADAPTIVE_1H","ADAPTIVE","1h",true));
        if(FU.equals(market)){
            p.add(new Spec("BASE_4H","BASE","4h",false));p.add(new Spec("IS_4H","IS","4h",false));p.add(new Spec("IB_4H","IB","4h",true));p.add(new Spec("ALL_4H","ALL","4h",true));p.add(new Spec("ADAPTIVE_4H","ADAPTIVE","4h",false));
        }
        return p;
    }
    static class Trade {
        String symbol,regime,selected;long closed;double net,stress;boolean uncertain;
        Trade(){}
        Trade(String symbol,String regime,String selected,long closed,double net,double stress,boolean uncertain){
            this.symbol=symbol;this.regime=regime;this.selected=selected;this.closed=closed;this.net=net;this.stress=stress;this.uncertain=uncertain;
        }
    }
    static class Pending {String regime,selected;double net,extra;boolean uncertain;}
    static class Profile {
        PaperLedger.Account account=new PaperLedger.Account();
        ArrayList<Trade> trades=new ArrayList<>();
        Map<String,Pending> pending=new LinkedHashMap<>();
        long signals,entries,rejects,waits,closed;
        String last="در انتظار",chosen="WAIT",lastSymbol="",lastRegime="";
        long lastAt;
        double peak=100,maxDd,totalNet,totalStress;
        void sample(String market){double eq=account.walletEquity(market);peak=Math.max(peak,eq);maxDd=Math.max(maxDd,100*(peak-eq)/Math.max(peak,1));}
    }
    static class LabMarket {
        boolean enabled;long generation;int cursor;long lastCycle,failures;
        String status="خاموش";
        Map<String,Long> candles=new LinkedHashMap<>();
        LinkedHashMap<String,Profile> profiles=new LinkedHashMap<>();
        LabMarket(){}
        LabMarket(String market){for(Spec s:specs(market))profiles.put(s.id,new Profile());}
    }
    static class State {
        int schema=1; LabMarket spot=new LabMarket(SP),futures=new LabMarket(FU);
        LabMarket market(String m){return switch(m){case SP->spot;case FU->futures;default->throw new IllegalArgumentException("بازار نامعتبر");};}
    }
    record Score(int trades,int symbols,int wins,int uncertain,double net,double stress,Double profitFactor,double drawdown,double value,boolean qualified){}
    static Score score(Profile p,String regime,long before){
        List<Trade> ts=p.trades.stream().filter(t->t.closed<before&&(regime==null||regime.equals(t.regime))).toList();
        double net=0,stress=0,gain=0,loss=0,peak=100,eq=100,dd=0;int wins=0,uncertain=0;Set<String> symbols=new HashSet<>();
        for(Trade t:ts){net+=t.net;stress+=t.stress;if(t.stress>0){gain+=t.stress;wins++;}else loss-=t.stress;
            if(t.uncertain)uncertain++;symbols.add(t.symbol);eq+=t.stress;peak=Math.max(peak,eq);dd=Math.max(dd,100*(peak-eq)/peak);}
        Double pf=loss>0?gain/loss:null;double value=stress-.5*dd;
        boolean qualified=ts.size()>=MIN_TRADES&&symbols.size()>=3&&uncertain==0&&net>0&&stress>0&&gain>=1.2*loss&&dd<=5&&value>0;
        return new Score(ts.size(),symbols.size(),wins,uncertain,net,stress,pf,dd,value,qualified);
    }
    static Spec choose(LabMarket m,String market,String frame,String regime,long now,Map<String,PaperSignal.Plan> plans){
        if(!Set.of(ServerIndicators.UP,ServerIndicators.DOWN,ServerIndicators.RANGE).contains(regime))return null;
        Spec best=null;double value=Double.NEGATIVE_INFINITY;
        for(Spec s:specs(market)){
            if(!s.frame.equals(frame)||s.rule.equals("ADAPTIVE"))continue;
            boolean rev=s.rule.endsWith("_REV");if(rev!=regime.equals(ServerIndicators.RANGE))continue;
            PaperSignal.Plan p=plans.get(s.id);if(p==null||!p.eligible())continue;
            if(regime.equals(ServerIndicators.UP)&&p.direction()!=1||regime.equals(ServerIndicators.DOWN)&&p.direction()!=-1)continue;
            Score q=score(m.profiles.get(s.id),regime,now);
            if(q.qualified&&(q.value>value)){best=s;value=q.value;}
        }
        return best;
    }
    static void capture(Profile p,PaperLedger.Position prior,String market){
        // Consume newly emitted partial and complete exit records exactly once, in chronological order.
        ArrayList<PaperLedger.Position> added=new ArrayList<>();
        for(var e:p.account.history){if(e==prior)break;added.add(e);}
        Collections.reverse(added);
        for(var e:added){
            Pending a=p.pending.get(e.id);if(a==null)throw new IllegalStateException("Shadow pending trade missing");
            a.net+=e.pnl;a.extra+=.0005*e.qty*(e.entry+e.exit);
            if(FU.equals(market))a.extra+=.0001*e.entry*e.qty*Math.ceil(Math.max(0,e.closed-e.opened)/28800000d);
            a.uncertain|=e.fundingEstimated||e.fundingUnavailable||e.quoteFailed;
            if(!e.partial){
                p.trades.add(new Trade(e.symbol,a.regime,a.selected,e.closed,a.net,a.net-a.extra,a.uncertain));p.closed++;p.totalNet+=a.net;p.totalStress+=a.net-a.extra;
                while(p.trades.size()>WINDOW)p.trades.remove(0);p.pending.remove(e.id);
            }
        }
        for(var e:p.account.history)e.observedMarks.clear();
        while(p.account.history.size()>20)p.account.history.remove(p.account.history.size()-1);
        for(var e:p.account.open)while(e.observedMarks.size()>360)e.observedMarks.pollFirstEntry();
        p.sample(market);
    }
    static void mark(LabMarket m,String market,String symbol,PaperMarket.Price q,long now){
        for(Profile p:m.profiles.values()){
            boolean any=false;
            for(var pos:p.account.open)if(market.equals(pos.market)&&symbol.equals(pos.symbol)){
                any=true;
                if(q==null||!q.key().equals(pos.key())||!q.fresh(now)||q.time<pos.lastTime){pos.quoteFailed=true;Pending a=p.pending.get(pos.id);if(a!=null)a.uncertain=true;}
                else if(now-pos.lastTime>120000||q.fundingUnavailable){Pending a=p.pending.get(pos.id);if(a!=null)a.uncertain=true;}
            }
            if(any&&q!=null&&q.key().equals(market+":"+symbol)&&q.fresh(now)){
                var prior=p.account.history.isEmpty()?null:p.account.history.get(0);
                PaperLedger.mark(p.account,q,now);capture(p,prior,market);
            }
        }
    }
    static Map<String,PaperSignal.Plan> plans(String market,String symbol,String frame,ServerIndicators.Context ctx){
        Map<String,PaperSignal.Plan> plans=new LinkedHashMap<>();
        for(Spec s:specs(market))if(s.frame.equals(frame)&&!s.rule.equals("ADAPTIVE"))plans.put(s.id,ServerIndicators.plan(symbol,market,frame,ctx,s.rule));
        return plans;
    }
    /** Called under the lab lock after a fresh quote; no historical or active balances are imported. */
    static void evaluate(LabMarket m,String market,String symbol,String frame,ServerIndicators.Context ctx,Map<String,PaperSignal.Plan> plans,PaperMarket.Price q,long now){
        String key=symbol+":"+frame;
        if(m.candles.getOrDefault(key,0L)>=ctx.r().time)return;
        // Freeze ranking before any openings and use only already closed trades.
        Spec winner=choose(m,market,frame,ctx.regime(),now,plans);
        for(Spec s:specs(market)){
            if(!s.frame.equals(frame))continue;Profile p=m.profiles.get(s.id);
            Spec selected=s.rule.equals("ADAPTIVE")?winner:s;
            PaperSignal.Plan plan=selected==null?null:plans.get(selected.id);
            p.lastAt=now;p.lastSymbol=symbol;p.lastRegime=ctx.regime();p.chosen=selected==null?"WAIT":selected.id;
            if(plan==null||!plan.eligible()){
                p.waits++;p.last=selected==null?"WAIT • هیچ راهبرد هم‌رژیم دارای ۲۰ معامله معتبر و امتیاز مثبت نیست":plan==null?"WAIT • داده ناقص":plan.reason;continue;
            }
            p.signals++;
            if(q==null){p.rejects++;p.last="WAIT • قیمت ورود معتبر نیست";continue;}
            try{
                var pos=PaperLedger.open(p.account,plan,q,10,.5,"SHADOW",selected.managed,now);
                Pending pending=new Pending();pending.regime=ctx.regime();pending.selected=selected.id;p.pending.put(pos.id,pending);
                p.entries++;p.last=pos.side+" • ورود سایه‌ای "+symbol;p.sample(market);
            }catch(IllegalArgumentException ex){p.rejects++;p.last="WAIT • "+ex.getMessage();}
        }
        m.candles.put(key,ctx.r().time);
    }
    private final ServerStore active;
    private final ServerEngine.Feed feed;
    private final Path file;
    private final ScheduledExecutorService workers=Executors.newScheduledThreadPool(2);
    private State state;
    private String unavailable="";
    private final Map<String,String> errors=new ConcurrentHashMap<>();
    ServerShadow(ServerStore active,ServerEngine.Feed feed){
        this.active=active;this.feed=feed;file=active.directory().resolve("shadow-3.2.json");
        try{
            if(Files.exists(file)){
                if(Files.size(file)>16_000_000)throw new IOException("Shadow ledger too large");
                state=ServerStore.JSON.fromJson(Files.readString(file),State.class);validate(state);
            }else state=new State();
            // The active emergency gate also survives restart; do not auto-rearm a paused lab.
            for(LabMarket m:List.of(state.spot,state.futures))if(m.enabled){m.enabled=false;m.generation++;m.status="راه‌اندازی مجدد؛ شروع دستی لازم است";}
        }catch(Exception e){unavailable="دفتر سایه قابل خواندن نیست؛ برای جلوگیری از بازنویسی داده‌ها غیرفعال شد";state=new State();}
    }
    static void validate(State s)throws IOException{
        if(s==null||s.schema!=1||s.spot==null||s.futures==null)throw new IOException("Invalid shadow ledger");
        for(String market:List.of(SP,FU)){
            LabMarket m=s.market(market);
            if(m.profiles==null||m.candles==null||m.profiles.size()!=specs(market).size())throw new IOException("Invalid shadow profiles");
            for(Spec spec:specs(market)){
                Profile p=m.profiles.get(spec.id);
                if(p==null||p.account==null||p.trades==null||p.pending==null||p.trades.size()>WINDOW||p.account.open==null||p.account.open.size()>3||p.account.history==null||p.account.used==null||!Double.isFinite(p.account.cash)||p.account.cash<0||!Double.isFinite(p.account.spotCash)||p.account.spotCash<0||p.account.spotCash>p.account.cash+1e-8||p.pending.size()!=p.account.open.size())throw new IOException("Invalid shadow account");
                for(var pos:p.account.open)if(!market.equals(pos.market)||!p.pending.containsKey(pos.id)||!Double.isFinite(pos.qty)||pos.qty<=0||!Double.isFinite(pos.lastPrice)||pos.lastPrice<=0||!Double.isFinite(pos.margin)||pos.margin<=0||!Double.isFinite(pos.entry)||pos.entry<=0)throw new IOException("Invalid shadow position");
                for(Trade t:p.trades)if(t==null||!Double.isFinite(t.net)||!Double.isFinite(t.stress)||!ServerIndicators.REGIMES.contains(t.regime))throw new IOException("Invalid shadow trades");
            }
        }
    }
    private synchronized <T> T transact(Function<State,T> op){
        if(!unavailable.isEmpty())throw new IllegalStateException(unavailable);
        State next=ServerStore.JSON.fromJson(ServerStore.JSON.toJson(state),State.class);
        T result=op.apply(next);
        try{
            validate(next);
            byte[] data=ServerStore.JSON.toJson(next).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(data.length>16_000_000)throw new IOException("Shadow ledger too large");
            Path tmp=file.resolveSibling("shadow-3.2.tmp");
            try(FileOutputStream out=new FileOutputStream(tmp.toFile())){out.write(data);out.getFD().sync();}
            Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);state=next;return result;
        }catch(IOException e){throw new UncheckedIOException("Shadow ledger write failed",e);}
    }
    synchronized State snapshot(){return ServerStore.JSON.fromJson(ServerStore.JSON.toJson(state),State.class);}
    void configure(String market,boolean enabled){
        if(enabled&&active.snapshot().account.emergency)throw new IllegalArgumentException("توقف اضطراری فعال است");
        transact(s->{LabMarket m=s.market(market);
            if(enabled&&active.snapshot().account.emergency)throw new IllegalArgumentException("توقف اضطراری فعال است");
            m.enabled=enabled;m.generation++;m.status=enabled?"آزمایش زنده سایه‌ای فعال شد":"ورود سایه‌ای متوقف شد؛ پایش پوزیشن ادامه دارد";return null;});
    }
    void pauseAll(){
        // If a damaged shadow ledger is unavailable, the active emergency action must still succeed.
        synchronized(this){if(!unavailable.isEmpty()||!state.spot.enabled&&!state.futures.enabled)return;}
        try{transact(s->{for(LabMarket m:List.of(s.spot,s.futures)){m.enabled=false;m.generation++;m.status="توقف اضطراری";}return null;});}catch(RuntimeException e){synchronized(this){for(LabMarket m:List.of(state.spot,state.futures)){m.enabled=false;m.generation++;m.status="توقف اضطراری؛ ذخیره ناموفق";}}errors.put("emergency","توقف اضطراری فعال است؛ ذخیره وضعیت سایه ناموفق");}
    }
    void launch(){
        workers.scheduleWithFixedDelay(()->safeTick(SP),3,10,TimeUnit.SECONDS);
        workers.scheduleWithFixedDelay(()->safeTick(FU),6,10,TimeUnit.SECONDS);
    }
    void safeTick(String market){try{tick(market);errors.remove(market);}catch(Exception e){errors.put(market,ServerEngine.diagnostic(e));}}
    void tick(String market)throws Exception{
        State copy=snapshot();LabMarket start=copy.market(market);
        if(!unavailable.isEmpty())return;
        if(!start.enabled&&start.profiles.values().stream().allMatch(p->p.account.open.isEmpty()))return;
        String symbol=SYMBOLS[Math.floorMod(start.cursor,SYMBOLS.length)];long now=System.currentTimeMillis();
        boolean hasOpen=start.profiles.values().stream().flatMap(p->p.account.open.stream()).anyMatch(p->p.symbol.equals(symbol));
        String error="";
        if(hasOpen){
            PaperMarket.Price price=null;try{price=feed.quote(symbol,market);}catch(Exception e){error=ServerEngine.diagnostic(e);}
            PaperMarket.Price q=price;transact(s->{mark(s.market(market),market,symbol,q,System.currentTimeMillis());return null;});
        }
        // Increment cursor even during outages so a broken instrument cannot starve the others.
        final String markError=error;
        transact(s->{LabMarket m=s.market(market);m.cursor=(start.cursor+1)%SYMBOLS.length;m.lastCycle=System.currentTimeMillis();if(!markError.isEmpty()){m.failures++;m.status="خطا در پایش "+symbol+" • "+markError;}return null;});
        if(!start.enabled||active.snapshot().account.emergency)return;
        for(String frame:FU.equals(market)?List.of("1h","4h"):List.of("1h")){
            if(start.candles.getOrDefault(symbol+":"+frame,0L)+PaperSignal.period(frame)>now)continue;
            try{
                var result=feed.technical(symbol,market,frame);
                long t=System.currentTimeMillis();
                long period=PaperSignal.period(frame);
                if(result.time>t||t-result.time>period+60000||result.candles.length<78)throw new IllegalArgumentException("Insufficient or stale shadow candles");
                var ctx=ServerIndicators.context(result);var plans=plans(market,symbol,frame,ctx);
                PaperMarket.Price price=null;String quoteError="";
                if(plans.values().stream().anyMatch(PaperSignal.Plan::eligible))try{price=feed.quote(symbol,market);}catch(Exception ex){quoteError=ServerEngine.diagnostic(ex);}
                final PaperMarket.Price q=price;final String qe=quoteError;
                transact(s->{LabMarket m=s.market(market);
                    if(!m.enabled||m.generation!=start.generation||active.snapshot().account.emergency)return null;
                    evaluate(m,market,symbol,frame,ctx,plans,q,System.currentTimeMillis());m.lastCycle=System.currentTimeMillis();
                    m.status="آخرین بررسی "+symbol+" "+frame+" • "+ServerIndicators.label(ctx.regime())+(qe.isEmpty()?"":" • خطای قیمت "+qe);
                    if(!qe.isEmpty())m.failures++;return null;});
            }catch(Exception e){
                String diag=ServerEngine.diagnostic(e);
                transact(s->{LabMarket m=s.market(market);if(m.generation==start.generation){m.failures++;m.status="خطای تحلیل "+symbol+" "+frame+" • "+diag;}return null;});
            }
        }
    }
    synchronized Map<String,Object> status(long now){
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("available",unavailable.isEmpty());result.put("error",unavailable);result.put("symbols",SYMBOLS);result.put("window",WINDOW);result.put("minTrades",MIN_TRADES);
        for(String market:List.of(SP,FU)){
            LabMarket m=state.market(market);Map<String,Object> info=new LinkedHashMap<>();info.put("enabled",m.enabled);info.put("status",m.status);info.put("lastCycle",m.lastCycle);info.put("failures",m.failures);info.put("error",errors.getOrDefault(market,""));
            ArrayList<Map<String,Object>> rows=new ArrayList<>();
            for(Spec spec:specs(market)){
                Profile p=m.profiles.get(spec.id);Map<String,Object> row=new LinkedHashMap<>();
                row.put("id",spec.id);row.put("frame",spec.frame);row.put("managed",spec.managed);row.put("adaptive",spec.rule.equals("ADAPTIVE"));row.put("equity",p.account.walletEquity(market));row.put("cash",p.account.free(market));row.put("open",p.account.open.size());row.put("entries",p.entries);row.put("signals",p.signals);row.put("waits",p.waits);row.put("rejects",p.rejects);row.put("closed",p.closed);row.put("last",p.last);row.put("chosen",p.chosen);row.put("symbol",p.lastSymbol);row.put("regime",p.lastRegime);row.put("at",p.lastAt);row.put("maxDd",p.maxDd);row.put("totalNet",p.totalNet);row.put("totalStress",p.totalStress);
                row.put("score",score(p,null,now+1));Map<String,Score> regimes=new LinkedHashMap<>();for(String r:ServerIndicators.REGIMES)regimes.put(r,score(p,r,now+1));row.put("regimes",regimes);
                ArrayList<Object> positions=new ArrayList<>();for(var p0:p.account.open)positions.add(Map.of("symbol",p0.symbol,"side",p0.side,"frame",p0.frame,"margin",p0.margin,"entry",p0.entry,"net",p0.netAt(p0.lastPrice),"stale",p0.quoteFailed||now-p0.lastTime>120000));
                row.put("positions",positions);row.put("recent",p.trades.subList(Math.max(0,p.trades.size()-5),p.trades.size()));rows.add(row);
            }
            rows.sort(Comparator.comparing((Map<String,Object> r)->(String)r.get("frame")).thenComparing(r->!((Score)r.get("score")).qualified).thenComparingDouble(r->-((Score)r.get("score")).value));
            info.put("profiles",rows);result.put(market,info);
        }return result;
    }
    @Override public void close(){workers.shutdownNow();}
}
