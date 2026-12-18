package com.mahlin.crypto;

import android.app.job.*;
import android.content.*;
public class PaperJob extends JobService {
    static final int ID=7826;
    private Thread worker;
    static boolean schedule(Context c){
        JobScheduler js=(JobScheduler)c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if(js==null)return false;
        if(js.getPendingJob(ID)!=null)return true;
        return js.schedule(new JobInfo.Builder(ID,new ComponentName(c,PaperJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(15*60*1000L).build())==JobScheduler.RESULT_SUCCESS;
    }
    static void cancelIfIdle(Context c){
        try{PaperLedger.Account a=PaperStore.load(c);if(!a.auto&&a.open.isEmpty()){JobScheduler js=(JobScheduler)c.getSystemService(Context.JOB_SCHEDULER_SERVICE);if(js!=null)js.cancel(ID);}}catch(Exception ignored){}
    }
    @Override public boolean onStartJob(JobParameters p){
        worker=new Thread(()->{
            PaperEngine.cycle(this,true);
            if(!Thread.currentThread().isInterrupted())jobFinished(p,false);
        });worker.start();return true;
    }
    @Override public boolean onStopJob(JobParameters p){if(worker!=null)worker.interrupt();return true;}
}
