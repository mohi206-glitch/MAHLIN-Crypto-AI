package com.mahlin.crypto;

import android.content.Context;
import android.util.AtomicFile;
import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class PaperStore {
    private static final Gson GSON=new Gson();
    private static AtomicFile file(Context c){return new AtomicFile(new File(c.getFilesDir(),"demo-ledger-v1.json"));}
    interface Work<T>{T apply(PaperLedger.Account a);}
    static synchronized PaperLedger.Account load(Context c){
        AtomicFile f=file(c);
        try(FileInputStream in=f.openRead()){
            if(in.available()>2*1024*1024)throw new IOException("Ledger size invalid");
            PaperLedger.Account a=GSON.fromJson(new InputStreamReader(in,StandardCharsets.UTF_8),PaperLedger.Account.class);
            if(a==null||!Double.isFinite(a.cash)||a.cash<0||a.open==null||a.history==null||a.used==null)throw new IOException("Invalid ledger");
            if(a.riskRulesVersion<2){
                a.riskRulesVersion=2;a.auto=false;a.starting=10000;a.autoMargin=10;
                for(PaperLedger.Position p:a.open){
                    p.fundingThrough=System.currentTimeMillis();
                    for(PaperLedger.Position old:a.history)if(old.partial&&p.id.equals(old.id))p.banked+=old.pnl;
                    p.target=p.targetPrice();
                }
                a.lastStatus="قواعد جدید مدیریت سرمایه؛ ربات را دوباره فعال کنید";
                for(PaperLedger.Position p:a.open)PaperLedger.configure(p);
                PaperLedger.rollDay(a,System.currentTimeMillis());save(c,a);
            }
            return a;
        }catch(FileNotFoundException e){if(f.getBaseFile().exists())throw new IllegalStateException("دفتر دمو قابل خواندن نیست");PaperLedger.Account a=new PaperLedger.Account();a.riskRulesVersion=2;return a;}
        catch(Exception e){throw new IllegalStateException("دفتر دمو قابل خواندن نیست؛ بازنشانی خودکار انجام نشد",e);}
    }
    private static void save(Context c,PaperLedger.Account a){
        AtomicFile f=file(c);FileOutputStream stream=null;
        try{stream=f.startWrite();stream.write(GSON.toJson(a).getBytes(StandardCharsets.UTF_8));f.finishWrite(stream);}
        catch(Exception e){if(stream!=null)f.failWrite(stream);throw new IllegalStateException("ذخیره حساب دمو ناموفق بود",e);}
    }
    static synchronized <T> T transact(Context c,Work<T> work){
        PaperLedger.Account a=load(c);T result=work.apply(a);save(c,a);return result;
    }
}
