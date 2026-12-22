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
    static final class State {
        PaperLedger.Account account = new PaperLedger.Account();
        long generation;
        String scanStatus = "هنوز اسکن نشده", quoteStatus = "در انتظار بررسی";
        long lastScan, lastQuote;
        int total, scanned, failures;
        ArrayList<PaperSignal.Plan> opportunities = new ArrayList<>();
        int manualRemaining;
        int durationHours=-1;
        long scanStarted;
        LinkedHashSet<String> watch=new LinkedHashSet<>();
        {for(String base:Market.WATCH)watch.add(base+"USDT");}
        boolean alertsOn;
        int drop=5;
        Map<String,Long> alertTimes=new HashMap<>();
        ArrayList<ServerDesk.Notice> alerts=new ArrayList<>();
        State(){account.riskRulesVersion=2;}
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
            }else{state=new State();save(state);}
        }catch(Exception e){close();throw new IOException("Cannot read existing ledger; no reset performed", e);}
    }
    private static void validate(State s) throws IOException {
        if(s==null||s.account==null||s.opportunities==null||s.account.open==null||s.account.history==null||s.account.used==null||
            !Double.isFinite(s.account.cash)||s.account.cash<0||!Double.isFinite(s.account.starting)||s.account.starting<=0)
            throw new IOException("Invalid ledger");
        for(PaperLedger.Position p:s.account.open)
            if(p==null||p.id==null||p.symbol==null||p.market==null||!Double.isFinite(p.qty)||p.qty<=0||!Double.isFinite(p.entry)||p.entry<=0||
                !Double.isFinite(p.lastPrice)||p.lastPrice<=0||!Double.isFinite(p.margin)||p.margin<=0||!Double.isFinite(p.stop)||p.stop<=0)
                throw new IOException("Invalid position");
    }
    private static State copy(State s){return JSON.fromJson(JSON.toJson(s),State.class);}
    synchronized State snapshot(){return copy(state);}
    synchronized <T> T transact(Function<State,T> operation) {
        State next=copy(state);
        T result=operation.apply(next);
        try{validate(next);save(next);}catch(IOException e){throw new UncheckedIOException("Ledger write failed",e);}
        state=next;
        return result;
    }
    private void save(State next) throws IOException {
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

