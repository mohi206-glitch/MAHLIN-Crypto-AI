package com.mahlin.crypto;
import java.util.*;

/** Descriptive history, not a prediction. Partial exits are separate execution records. */
final class PaperReport {
    static class Stats {
        int count,wins,losses,flat;
        double net,grossWin,grossLoss,fees;
        void add(PaperLedger.Position p){
            count++;net+=p.pnl;fees+=p.openFee+p.exitFee;
            if(p.pnl>1e-8){wins++;grossWin+=p.pnl;}else if(p.pnl<-1e-8){losses++;grossLoss-=p.pnl;}else flat++;
        }
        double winRate(){return count==0?0:100.0*wins/count;}
    }
    static class Report {
        final Stats all=new Stats(),longs=new Stats(),shorts=new Stats(),auto=new Stats(),manual=new Stats();
        final Map<String,Stats> symbols=new HashMap<>();
        boolean truncated;
    }
    static Report analyze(PaperLedger.Account a,long now){
        Report r=new Report();long cutoff=now-90*PaperLedger.DAY;
        r.truncated=a.history.size()>=200;
        for(PaperLedger.Position p:a.history){
            if(p.closed<cutoff||p.closed>now||!Double.isFinite(p.pnl))continue;
            r.all.add(p);("SHORT".equals(p.side)?r.shorts:r.longs).add(p);("AUTO".equals(p.source)?r.auto:r.manual).add(p);
            r.symbols.computeIfAbsent(p.symbol,x->new Stats()).add(p);
        }
        return r;
    }
}
