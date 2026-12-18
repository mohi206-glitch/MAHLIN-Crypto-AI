package com.mahlin.crypto;

import android.content.Context;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class PaperEngine {
    private static final AtomicBoolean RUNNING=new AtomicBoolean();
    static String cycle(Context c,boolean allowNew){
        if(!RUNNING.compareAndSet(false,true))return "بررسی دیگری در حال اجراست";
        int closed=0,opened=0,failed=0,examined=0;
        try{
            PaperLedger.Account initial=PaperStore.load(c);
            long deadline=android.os.SystemClock.elapsedRealtime()+75000L;
            Set<String> checked=new HashSet<>();
            for(PaperLedger.Position p:initial.open){
                if(Thread.currentThread().isInterrupted()||android.os.SystemClock.elapsedRealtime()>deadline)break;
                if(!checked.add(p.key()))continue;
                try{PaperMarket.Price q=PaperMarket.quote(p.symbol,p.market);if(Thread.currentThread().isInterrupted())break;closed+=PaperStore.transact(c,a->PaperLedger.mark(a,q,System.currentTimeMillis()));}
                catch(Exception e){failed++;}
            }
            PaperLedger.Account latest=PaperStore.load(c);
            if(allowNew&&latest.auto&&System.currentTimeMillis()<latest.autoUntil&&latest.open.size()<3&&(latest.lastScan==0||System.currentTimeMillis()-latest.lastScan>=300000L)&&PaperLedger.autoBlock(latest,System.currentTimeMillis()).isEmpty()){
                List<String> watch=WatchSettings.watch(c);
                int count=Math.min(3,watch.size());
                for(int i=0;i<count;i++){
                    if(Thread.currentThread().isInterrupted()||android.os.SystemClock.elapsedRealtime()>deadline)break;
                    final String market=latest.autoMarket;
                    String symbol=PaperMarket.symbol(watch.get((latest.scanOffset+i)%watch.size()));
                    try{
                        PaperSignal.Plan plan=PaperMarket.plan(symbol,market,"1h");examined++;
                        if(!plan.eligible())continue;
                        if(latest.autoConfirm){Indicators.Result higher=PaperMarket.technical(symbol,market,"4h");
                            if(!PaperSignal.confirmed(plan,higher,System.currentTimeMillis()))continue;plan.confirmation="روند ۴ساعته هم‌جهت";}
                        PaperMarket.Price q=PaperMarket.quote(symbol,market);
                        if(Thread.currentThread().isInterrupted())break;
                        boolean did=PaperStore.transact(c,a->{
                            long now=System.currentTimeMillis();
                            if(!a.auto||now>=a.autoUntil||!market.equals(a.autoMarket)||a.autoConfirm!=latest.autoConfirm||a.open.size()>=3||!PaperLedger.autoBlock(a,now).isEmpty())return false;
                            try{PaperLedger.open(a,plan,q,a.autoMargin,a.autoRiskPercent,"AUTO",a.autoManaged,now);a.autoPause="";return true;}catch(IllegalArgumentException ex){a.autoPause=ex.getMessage();return false;}
                        });if(did)opened++;
                    }catch(Exception e){failed++;}
                }
                final int countFinal=count;PaperStore.transact(c,a->{a.scanOffset=(a.scanOffset+countFinal)%Math.max(1,watch.size());a.lastScan=System.currentTimeMillis();return null;});
            }
            final String result="بررسی: "+examined+" | بازشدن: "+opened+" | خروج: "+closed+" | خطا: "+failed;
            PaperStore.transact(c,a->{a.lastCycle=System.currentTimeMillis();a.lastStatus=result;PaperLedger.rollDay(a,System.currentTimeMillis());String halt=PaperLedger.autoBlock(a,System.currentTimeMillis());if(!halt.isEmpty())a.autoPause=halt;else if(a.auto&&a.autoPause!=null&&a.autoPause.startsWith("توقف ورود"))a.autoPause="";if(a.auto&&System.currentTimeMillis()>=a.autoUntil)a.auto=false;return null;});
            return result;
        }catch(Exception e){return "بررسی دمو ناموفق: "+MainActivity.message(e);}
        finally{RUNNING.set(false);}
    }
}
