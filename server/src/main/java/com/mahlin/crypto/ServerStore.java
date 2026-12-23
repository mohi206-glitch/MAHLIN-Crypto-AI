package com.mahlin.crypto;

import com.google.gson.Gson;
import java.io.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

final class ServerStore implements AutoCloseable {
    static final Gson JSON = new Gson();
    static final class Bot {
        String autoMarket,autoPause="";
        int autoLeverage=1,scanOffset;
        double autoMargin=10,autoRiskPercent=.5;
        boolean auto,autoConfirm,autoManaged;
        long autoUntil;
        Bot(){}
        Bot(String market){autoMarket=market;}
        long generation;
        String scanStatus = "هنوز اسکن نشده";
        long lastScan;
        int total, scanned, failures;
        ArrayList<PaperSignal.Plan> opportunities = new ArrayList<>();
        int manualRemaining,manualGoal;
        ArrayList<String> manualSymbols=new ArrayList<>();
        int durationHours=-1;
        long scanStarted;
    }
    static final class State {
        PaperLedger.Account account = new PaperLedger.Account();
        ArrayList<Event> events=new ArrayList<>();
        void event(String action,String item){events.add(0,new Event(System.currentTimeMillis(),action,item));while(events.size()>100)events.remove(events.size()-1);}
        record Event(long time,String action,String item){}
        int schema;
        ArrayList<double[]> curve=new ArrayList<>();
        String quoteStatus="در انتظار بررسی";
        long lastQuote;
        Bot spot=new Bot("SPOT"), futures=new Bot("FUTURES");
        Bot bot(String market){
            return switch(market){case "SPOT"->spot;case "FUTURES"->futures;default->throw new IllegalArgumentException("بازار نامعتبر");};
        }
        LinkedHashSet<String> watch=new LinkedHashSet<>();
        {for(String base:Market.WATCH)watch.add(base+"USDT");}
        boolean alertsOn;
        int drop=5;
        Map<String,Long> alertTimes=new HashMap<>();
        ArrayList<ServerDesk.Notice> alerts=new ArrayList<>();
        State(){account.riskRulesVersion=3;}
    }
    private final Path file;
    private final FileChannel channel;
    private final FileLock lock;
    private State state;
    ServerStore(Path directory) throws IOException {
        Files.createDirectories(directory);
        file=directory.resolve("ledger.json");
        channel=FileChannel.open(directory.resolve("server.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock l;
        try{l=channel.tryLock();}catch(OverlappingFileLockException e){channel.close();throw new IOException("Server already running",e);}
        if(l==null){channel.close();throw new IOException("Server already running");}
        lock=l;
        try{
            if(Files.exists(file)){
                if(Files.size(file)>8_000_000)throw new IOException("Ledger too large");
                state=JSON.fromJson(Files.readString(file),State.class);
                validate(state);
                if(state.schema>4)throw new IOException("Newer ledger");
                if(state.schema<3){
                    backup("before-v3-"+System.currentTimeMillis());
                    var old=state.account;
                    var bot=state.bot(old.autoMarket);
                    bot.autoLeverage=old.autoLeverage;bot.autoMargin=old.autoMargin;bot.autoRiskPercent=old.autoRiskPercent;
                    bot.autoConfirm=old.autoConfirm;bot.autoManaged=old.autoManaged;
                    old.auto=false;
                    bot.scanStatus="ارتقا انجام شد • برای شروع دوباره تنظیمات را بررسی کنید";
                    state.schema=3;save(state);
                }
                if(state.schema<4){
                    backup("before-v31-"+System.currentTimeMillis());
                    state.account.migrateWallets();
                    for(var position:state.account.open){position.migrateTarget();position.quoteFailed=true;}
                    long oldDay=state.account.lossDay;double oldLoss=state.account.dayLoss,oldStart=state.account.dayStart;
                    state.account.lossDay=-1;PaperLedger.rollDay(state.account,System.currentTimeMillis());
                    if(oldDay==state.account.lossDay){state.account.dayLoss=Math.max(oldLoss,state.account.dayLoss);state.account.dayStart=Math.min(oldStart,state.account.dayStart);}
                    for(var b:List.of(state.spot,state.futures)){b.auto=false;b.manualRemaining=0;b.generation++;b.scanStatus="ارتقا ۳.۱؛ تنظیمات را بررسی و دوباره آغاز کنید";}
                    state.account.riskRulesVersion=3;state.schema=4;validate(state);save(state);
                }
            }else{state=new State();state.schema=4;save(state);}
        }catch(Exception e){close();throw new IOException("Cannot read existing ledger; no reset performed", e);}
    }
    private static void validate(State s) throws IOException {
        if(s==null||s.spot==null||s.futures==null||!"SPOT".equals(s.spot.autoMarket)||!"FUTURES".equals(s.futures.autoMarket)||s.account==null||s.spot.opportunities==null||s.futures.opportunities==null||s.account.open==null||s.account.history==null||s.account.used==null||
            !Double.isFinite(s.account.cash)||s.account.cash<0||!Double.isFinite(s.account.starting)||s.account.starting<=0)
            throw new IOException("Invalid ledger");
        if(s.schema>=4&&(!Double.isFinite(s.account.spotCash)||s.account.spotCash<-1e-8||s.account.spotCash>s.account.cash+1e-8))throw new IOException("Invalid wallet balance");
        for(PaperLedger.Position p:s.account.open)
            if(p==null||p.id==null||p.symbol==null||p.market==null||!Double.isFinite(p.qty)||p.qty<=0||!Double.isFinite(p.entry)||p.entry<=0||
                !Double.isFinite(p.lastPrice)||p.lastPrice<=0||!Double.isFinite(p.margin)||p.margin<=0||!Double.isFinite(p.stop)||p.stop<=0||!Double.isFinite(p.target)||p.target<=0||!Double.isFinite(p.funding)||!Double.isFinite(p.openFee)||p.openFee<0||!Set.of("SPOT","FUTURES").contains(p.market)||!Set.of("LONG","SHORT").contains(p.side))
                throw new IOException("Invalid position");
    }
    Path directory(){return file.getParent();}
    private static State copy(State s){return JSON.fromJson(JSON.toJson(s),State.class);}
    synchronized State snapshot(){return copy(state);}
    synchronized <T> T transact(Function<State,T> operation) {
        State next=copy(state);
        T result=operation.apply(next);
        try{validate(next);save(next);}catch(IOException e){throw new UncheckedIOException("Ledger write failed",e);}
        state=next;
        return result;
    }
    private String savedDay="";
    private void backup(String name) throws IOException {
        Path dir=Files.createDirectories(file.resolveSibling("backups"));
        Path out=dir.resolve(name+".json");
        if(Files.exists(out))return;
        Path temp=Files.createTempFile(dir,"copy",".tmp");
        try{
            Files.copy(file,temp,StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp,out,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(temp);}
    }
    private void save(State next) throws IOException {
        long now=System.currentTimeMillis();
        String day=java.time.LocalDate.now().toString();
        if(!day.equals(savedDay)&&Files.exists(file)){
            try{
                backup("ledger-"+day);
                try(var files=Files.list(file.resolveSibling("backups"))){
                    for(Path p:files.filter(f->f.getFileName().toString().matches("ledger-[0-9]{4}-[0-9]{2}-[0-9]{2}[.]json")).sorted(Comparator.reverseOrder()).skip(14).toList())Files.deleteIfExists(p);
                }
                savedDay=day;
            }catch(IOException ex){System.err.println("Daily backup unavailable");}
        }
        if(next.curve.isEmpty()||now-next.curve.get(next.curve.size()-1)[0]>=60000){
            next.curve.add(new double[]{now,next.account.equity()});
            if(next.curve.size()>1440)next.curve.remove(0);
        }
        byte[] bytes=JSON.toJson(next).getBytes(StandardCharsets.UTF_8);
        Path tmp=file.resolveSibling("ledger.tmp");
        try(FileOutputStream out=new FileOutputStream(tmp.toFile())){
            out.write(bytes);out.getFD().sync();
        }
        // Refuse non-atomic fallback: keep the last complete ledger if replacement fails.
        Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    @Override public void close() throws IOException {try{lock.release();}finally{channel.close();}}
}

