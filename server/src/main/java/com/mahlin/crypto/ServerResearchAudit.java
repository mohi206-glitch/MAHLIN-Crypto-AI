package com.mahlin.crypto;

import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import com.google.gson.Gson;
import static com.mahlin.crypto.ServerResearch.*;

/** Reproducible, chronological research runner. Never writes the live ledger. */
public final class ServerResearchAudit {
    static final String[] MAIN=Arrays.copyOfRange(SYMBOLS,0,6), OTHER=Arrays.copyOfRange(SYMBOLS,6,12);
    static final Gson JSON=new Gson();
    record Series(String symbol,Bar[] bars,Feature[] f,double[] longP,double[] shortP){}
    static Series series(Path dir,String market,String symbol)throws Exception {
        List<String> lines=Files.readAllLines(dir.resolve(market+"_"+symbol+"_15m.csv"));if(!lines.get(0).contains("quoteVolume"))throw new IllegalArgumentException("Need quote turnover");
        Bar[] b=new Bar[lines.size()-1];for(int i=1;i<lines.size();i++){String[] s=lines.get(i).split(",");b[i-1]=new Bar(Long.parseLong(s[0]),Double.parseDouble(s[1]),Double.parseDouble(s[2]),Double.parseDouble(s[3]),Double.parseDouble(s[4]),Double.parseDouble(s[5]),Double.parseDouble(s[6]));}
        validate(b,STEP);Bar[] h=aggregate(b,4),f=aggregate(b,16);validate(h,HOUR);validate(f,FOUR);
        Feature[] x=new Feature[b.length];int j=0,k=0;for(int i=0;i<b.length;i++){while(j+1<h.length&&h[j+1].time()<=b[i].time())j++;while(k+1<f.length&&f[k+1].time()<=b[i].time())k++;x[i]=feature(b,i,h,j,f,k);}
        return new Series(symbol,b,x,new double[b.length],new double[b.length]);
    }
    static Series[] set(Path dir,String market,String[] names)throws Exception{
        Series[] s=new Series[names.length];for(int i=0;i<s.length;i++)s[i]=series(dir,market,names[i]);
        for(Series q:s)if(q.bars.length!=s[0].bars.length||q.bars[0].time()!=s[0].bars[0].time()||q.bars[q.bars.length-1].time()!=s[0].bars[s[0].bars.length-1].time())throw new IllegalArgumentException("Unaligned research series");return s;
    }
    static int first(Series[] s){for(int i=0;i<s[0].f.length;i++){boolean all=true;for(Series q:s)all&=q.f[i]!=null;if(all)return i;}throw new IllegalArgumentException("Insufficient warmup");}
    static void probabilities(Series[] s,double[] w){for(Series q:s)for(int i=0;i<q.f.length;i++)if(q.f[i]!=null){q.longP[i]=probability(q.f[i],1,w);q.shortP[i]=probability(q.f[i],-1,w);}}
    record Calibration(int examples,double brier,double baseline,double actual,double average){}
    static Calibration calibrate(Series[] s,int start,int end,boolean fu,double prior){
        int n=0,wins=0;double sum=0,pred=0,base=0;
        for(Series q:s)for(int i=start;i+HORIZON<end;i+=4){Feature f=q.f[i];if(f==null)continue;for(int dir:fu?new int[]{1,-1}:new int[]{1}){int y=label(q.bars,i,f,dir,end);if(y<0)continue;double p=dir==1?q.longP[i]:q.shortP[i];if(!Double.isFinite(p))continue;n++;wins+=y;sum+=(y-p)*(y-p);base+=(y-prior)*(y-prior);pred+=p;}}
        return n==0?new Calibration(0,0,0,0,0):new Calibration(n,sum/n,base/n,1d*wins/n,pred/n);
    }
    static final class Position{
        int dir,index;long opened;double entry,qty,notional,stop,target,initialRisk,initialStop;String regime;
        Position(Plan p,int index,long t,String regime){dir=p.direction();this.index=index;opened=t;entry=p.entry();qty=p.notional()/entry;notional=p.notional();stop=p.stop();initialStop=stop;target=p.target();initialRisk=p.risk();this.regime=regime;}
        double cost(double price,long t,boolean futures,boolean stress){
            double fee=(BASE_COST+(stress?EXTRA_COST:0))*(notional+price*qty);
            double funding=futures?FUND*(stress?2:1)*notional*Math.max(1,Math.ceil((t-opened)/28800000d)):0;
            return fee+funding;
        }
        double pnl(double price,long t,boolean fu,boolean stress){return dir*(price-entry)*qty-cost(price,t,fu,stress);}
    }
    static class Stats{
        String phase,market;Config config;int trades,wins,signals,rejected;double net,stress,grossWin,grossLoss,dd,baselineHold,endingEquity;long start,end;Map<String,Double> regimes=new TreeMap<>();
        double factor(){return grossLoss>0?grossWin/grossLoss:grossWin>0?100:0;}
        int positiveRegimes(){return (int)regimes.values().stream().filter(x->x>0).count();}
        boolean pass(){return qualifies(trades,net,stress,factor(),dd,positiveRegimes());}
    }
    static class Wallet{
        double equity=100,peak=100,dayStart=100,dayLoss=0;long day=-1;int streak;final Position[] pos;final Stats stat;final boolean futures;
        Wallet(int n,Stats s,boolean f){pos=new Position[n];stat=s;futures=f;}
        void close(int j,double px,long t){
            Position p=pos[j];if(p==null)return;double base=p.pnl(px,t,futures,false),stress=p.pnl(px,t,futures,true);
            if(!Double.isFinite(stress)||!Double.isFinite(base))throw new AssertionError("Nonfinite PnL");
            equity+=stress;stat.net+=base;stat.stress+=stress;stat.trades++;stat.regimes.merge(p.regime,stress,Double::sum);
            if(stress>0){stat.grossWin+=stress;stat.wins++;streak=0;}else{stat.grossLoss-=stress;dayLoss-=stress;if(stress<0)streak++;}
            pos[j]=null;
        }
        double marked(Series[] s,int i,boolean open,boolean adverse){
            double eq=equity;long t=s[0].bars[i].time();for(int j=0;j<pos.length;j++)if(pos[j]!=null){Bar b=s[j].bars[i];Position p=pos[j];double price=open?b.open():adverse?(p.dir==1?Math.max(b.low(),p.stop):Math.min(b.high(),p.stop)):b.close();eq+=p.pnl(price,t,futures,true);}return eq;
        }
        void sample(double eq){peak=Math.max(peak,eq);stat.dd=Math.max(stat.dd,100*(peak-eq)/Math.max(1,peak));}
    }
    static Stats replay(Series[] s,int from,int end,Config c,boolean futures,String phase){
        Stats out=new Stats();out.phase=phase;out.market=futures?"FUTURES":"SPOT";out.config=c;out.start=s[0].bars[from].time()-STEP+1;out.end=s[0].bars[end-1].time();Wallet w=new Wallet(s.length,out,futures);
        for(Series q:s)out.baselineHold+=100d/s.length*(q.bars[end-1].close()/q.bars[from].open()-1-2*(BASE_COST+EXTRA_COST));
        for(int i=from;i<end;i++){
            long openTime=s[0].bars[i].time()-STEP+1,t=s[0].bars[i].time();
            long day=Math.floorDiv(openTime,86400000L);if(day!=w.day){w.day=day;w.dayStart=w.marked(s,i,true,false);w.dayLoss=0;w.streak=0;}
            // Gaps are executed at the opening quote before new entries. Targets do not get optimistic gap fills.
            for(int j=0;j<s.length;j++)if(w.pos[j]!=null){Position p=w.pos[j];double px=s[j].bars[i].open();if(p.dir*(px-p.stop)<=0)w.close(j,px,openTime);else if(p.dir*(px-p.target)>=0)w.close(j,p.target,openTime);}
            double marked=w.marked(s,i,true,false);w.sample(marked);
            double reserved=0,risk=0;int count=0;for(Position p:w.pos)if(p!=null){reserved+=p.notional;risk+=p.initialRisk;count++;}
            // Rank eligible signals by previously observed quote turnover; deterministic tie by symbol order.
            int[] dirs=new int[s.length];double[] probs=new double[s.length];
            for(int j=0;j<s.length;j++){
                Feature f=s[j].f[i-1];int d=direction(f,c,futures,1);
                double prob=d==1?s[j].longP[i-1]:s[j].shortP[i-1];dirs[j]=direction(f,c,futures,prob);probs[j]=prob;
                if(dirs[j]!=0)out.signals++;
            }
            for(int z=0;z<s.length;z++){
                int j=-1;double best=-1;for(int l=0;l<s.length;l++)if(dirs[l]!=0&&s[l].f[i-1].turnover()>best){j=l;best=s[l].f[i-1].turnover();}
                if(j<0)break;int d=dirs[j];dirs[j]=0;Feature f=s[j].f[i-1];
                if(w.pos[j]!=null||count>=3||w.streak>=3||w.dayLoss+risk>=.02*w.dayStart||marked<=0||marked<.9*w.peak){out.rejected++;continue;}
                Plan plan=plan(f,c,d,s[j].bars[i].open(),marked,Math.max(0,Math.min(w.equity,marked)-reserved),risk,probs[j]);
                if(plan==null||w.dayLoss+risk+plan.risk()>.02*w.dayStart){out.rejected++;continue;}
                w.pos[j]=new Position(plan,j,openTime,f.regime());reserved+=plan.notional();risk+=plan.risk();count++;
            }
            w.sample(w.marked(s,i,false,true));
            for(int j=0;j<s.length;j++)if(w.pos[j]!=null){
                Bar b=s[j].bars[i];Position p=w.pos[j];double adverse=p.dir==1?b.low():b.high(),fav=p.dir==1?b.high():b.low();
                if(p.dir*(adverse-p.stop)<=0)w.close(j,p.stop,t);
                else if(p.dir*(fav-p.target)>=0)w.close(j,p.target,t);
                else if(t-p.opened>=HORIZON*STEP-1||i==end-1)w.close(j,b.close(),t);
                else if(c.trail()&&p.dir*(b.close()-p.entry)>=Math.abs(p.entry-p.initialStop)){
                    Feature f=s[j].f[i];if(f!=null){double next=trail(p.stop,p.dir,b.close(),f.atr());if(p.dir*(b.close()-next)>0)p.stop=next;}
                }
            }
            w.sample(w.marked(s,i,false,false));
        }
        out.endingEquity=w.equity;if(Math.abs(out.endingEquity-100-out.stress)>1e-7||Arrays.stream(w.pos).anyMatch(Objects::nonNull)||out.trades>out.signals)throw new AssertionError("Research accounting mismatch");return out;
    }
    static double rank(Stats x){return x.stress-.35*x.dd+Math.min(0,x.trades-50)*.05;}
    static String json(Stats a){return JSON.toJson(a);}
    static void row(java.io.PrintWriter o,Stats s){Config c=s.config;o.printf(Locale.ROOT,"%s,%s,%s,%d,%.2f,%.2f,%.2f,%s,%.2f,%d,%d,%d,%.8f,%.8f,%.8f,%.8f,%.8f,%d,%s,%d,%d%n",s.phase,s.market,c.family(),LOOK[c.look()],c.volume(),c.stop(),c.target(),c.trail(),c.probability(),s.signals,s.rejected,s.trades,s.net,s.stress,s.factor(),s.dd,s.baselineHold,s.positiveRegimes(),s.pass(),s.start,s.end);}
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);Map<String,Object> all=new LinkedHashMap<>();
        all.put("method","Frozen: Binance train/validation; non-overlapping Toobit final. Six original plus six cross-symbol.");
        all.put("gridPerMarket",grid().size());all.put("cost","0.15% base plus 0.05% stress per side; futures estimated 0.01%+0.01% per started 8h; 1x.");
        all.put("qualifiedForActive",false); // Research results never authorize or route orders.
        try(var csv=new java.io.PrintWriter(Files.newBufferedWriter(root.resolve("research-runs.csv"),StandardCharsets.UTF_8))){
            csv.println("phase,market,family,lookback,volume,stopATR,targetR,trail,probability,signals,rejected,trades,net,stress,profitFactor,drawdown,holdBenchmark,positiveRegimes,pass,start,end");
            Map<String,Object> selected=new LinkedHashMap<>();
            for(String market:List.of("SPOT","FUTURES")){
                boolean fu=market.equals("FUTURES");Series[] dev=set(root.resolve("development"),market,MAIN);int first=first(dev)+1,cut=dev[0].bars.length*3/4,end=dev[0].bars.length;
                // Train fixed logistic classifier only using labels that finish before cut; no final or validation labels.
                List<double[]> xs=new ArrayList<>();List<Integer> ys=new ArrayList<>();
                for(Series q:dev)for(int i=first;i+HORIZON<cut;i+=4){Feature f=q.f[i];if(f==null)continue;for(int d:fu?new int[]{1,-1}:new int[]{1}){int y=label(q.bars,i,f,d,cut);if(y>=0){xs.add(inputs(f,d));ys.add(y);}}}
                double[] weights=train(xs,ys);if(weights==null)throw new IllegalArgumentException("Insufficient classifier samples");double prior=ys.stream().mapToInt(y->y).average().orElseThrow();probabilities(dev,weights);
                List<Stats> train=new ArrayList<>();
                for(Config c:grid()){Stats a=replay(dev,first,cut,c,fu,"TRAIN");train.add(a);row(csv,a);}
                train.sort(Comparator.comparingDouble(ServerResearchAudit::rank).reversed());
                List<Stats> val=new ArrayList<>();
                // Preregistered shortlist size and rank: final Toobit never participates.
                for(Stats t:train.subList(0,24)){Stats a=replay(dev,cut+1,end,t.config,fu,"VALIDATION");val.add(a);row(csv,a);}
                val.sort(Comparator.comparingDouble(ServerResearchAudit::rank).reversed());
                Stats v=val.get(0),tr=train.stream().filter(t->t.config.equals(v.config)).findFirst().orElseThrow();
                System.err.printf(Locale.ROOT,"%s trained %d grids, model samples %d, selected %s train %.3f validation %.3f%n",market,train.size(),xs.size(),v.config,tr.stress,v.stress);
                Series[] a=set(root.resolve("final-data"),market,MAIN),b=set(root.resolve("final-data"),market,OTHER);
                if(a[0].bars[0].time()<=dev[0].bars[end-1].time()||b[0].bars[0].time()<=dev[0].bars[end-1].time())throw new AssertionError("Development overlaps final data");
                probabilities(a,weights);probabilities(b,weights);
                Stats fa=replay(a,first(a)+1,a[0].bars.length,v.config,fu,"FINAL_SAME_SYMBOLS"),fb=replay(b,first(b)+1,b[0].bars.length,v.config,fu,"FINAL_NEW_SYMBOLS");
                row(csv,fa);row(csv,fb);boolean pass=tr.stress>0&&v.stress>0&&fa.stress>0&&fb.stress>0&&fa.trades>=50&&fb.trades>=50&&fa.trades+fb.trades>=300&&fa.factor()>=1.5&&fb.factor()>=1.5&&fa.dd<=10&&fb.dd<=10&&fa.positiveRegimes()>=2&&fb.positiveRegimes()>=2;
                Map<String,Object> summary=new LinkedHashMap<>();summary.put("candidate",v.config);summary.put("weights",weights);summary.put("trainSamples",xs.size());summary.put("classPrior",prior);summary.put("train",tr);summary.put("validation",v);summary.put("sameSymbols",fa);summary.put("newSymbols",fb);summary.put("qualification",pass);
                summary.put("calibrationValidation",calibrate(dev,cut+1,end,fu,prior));summary.put("calibrationSame",calibrate(a,first(a)+1,a[0].bars.length,fu,prior));summary.put("calibrationNew",calibrate(b,first(b)+1,b[0].bars.length,fu,prior));selected.put(market,summary);
                System.err.printf(Locale.ROOT,"%s final: same trades %d stress %.4f PF %.3f DD %.3f; new trades %d stress %.4f PF %.3f DD %.3f; pass=%s%n",market,fa.trades,fa.stress,fa.factor(),fa.dd,fb.trades,fb.stress,fb.factor(),fb.dd,pass);
            }
            all.put("selected",selected);
        }
        Files.writeString(root.resolve("research-results.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(all));
    }
}
