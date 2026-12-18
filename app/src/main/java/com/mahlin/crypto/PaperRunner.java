package com.mahlin.crypto;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;

/**
 * Explicitly enabled, visible paper-only market polling service.
 * Android can suspend the device or kill the process; the periodic job remains a fallback.
 */
public final class PaperRunner extends Service {
    private static final String CHANNEL="mahlin_paper_robot", STOP="com.mahlin.crypto.STOP_PAPER";
    private static final int NOTICE=7827;
    static volatile boolean running;
    private ScheduledExecutorService executor;
    private android.app.NotificationManager notifications;
    static boolean start(Context c){
        try{
            Intent i=new Intent(c,PaperRunner.class);
            if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i);else c.startService(i);
            return true;
        }catch(RuntimeException e){return false;}
    }
    static void stop(Context c){try{c.stopService(new Intent(c,PaperRunner.class));}catch(RuntimeException ignored){}}
    @Override public void onCreate(){
        super.onCreate();notifications=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel channel=new NotificationChannel(CHANNEL,"MAHLIN • ربات دمو",NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("وضعیت پایش و معاملات مجازی در پس‌زمینه");notifications.createNotificationChannel(channel);
        }
    }
    Notification notice(String status){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Intent stop=new Intent(this,PaperRunner.class).setAction(STOP);
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent app=PendingIntent.getActivity(this,NOTICE,open,flags);
        PendingIntent halt=PendingIntent.getService(this,NOTICE+1,stop,flags);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.mahlin_notification).setContentTitle("MAHLIN • ربات دمو").setContentText(status)
            .setStyle(new Notification.BigTextStyle().bigText(status)).setContentIntent(app).setOngoing(true)
            .setOnlyAlertOnce(true).addAction(android.R.drawable.ic_menu_close_clear_cancel,"توقف ورود خودکار",halt).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        try{startForeground(NOTICE,notice("در حال بررسی بازار با پول مجازی"));}catch(RuntimeException e){stopSelf();return START_NOT_STICKY;}
        if(intent!=null&&STOP.equals(intent.getAction())){
            try{PaperStore.transact(this,a->{a.auto=false;return null;});}catch(Exception ignored){}
            PaperJob.cancelIfIdle(this);stopSelf();return START_NOT_STICKY;
        }
        try{
            PaperLedger.Account a=PaperStore.load(this);
            if(!a.auto||System.currentTimeMillis()>=a.autoUntil){stopSelf();return START_NOT_STICKY;}
        }catch(Exception e){stopSelf();return START_NOT_STICKY;}
        running=true;
        if(executor==null||executor.isShutdown()){
            executor=Executors.newSingleThreadScheduledExecutor();
            executor.scheduleWithFixedDelay(this::check,0,30,TimeUnit.SECONDS);
        }
        return START_STICKY;
    }
    private void check(){
        try{
            PaperLedger.Account a=PaperStore.load(this);
            if(!a.auto||System.currentTimeMillis()>=a.autoUntil){
                if(a.auto)PaperStore.transact(this,x->{if(System.currentTimeMillis()>=x.autoUntil)x.auto=false;return null;});
                PaperJob.cancelIfIdle(this);stopSelf();return;
            }
            PaperEngine.cycle(this,true);
            if(Thread.currentThread().isInterrupted())return;
            PaperLedger.Account latest=PaperStore.load(this);
            if(!latest.auto||System.currentTimeMillis()>=latest.autoUntil){stopSelf();return;}
            if(notifications!=null&&running)notifications.notify(NOTICE,notice("فقط دمو • باز: "+latest.open.size()+" | "+latest.lastStatus));
        }catch(Exception e){
            if(!Thread.currentThread().isInterrupted()&&notifications!=null&&running)try{notifications.notify(NOTICE,notice("دریافت داده یا بررسی ناموفق؛ تلاش بعدی خودکار"));}catch(RuntimeException ignored){}
        }
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){running=false;if(executor!=null)executor.shutdownNow();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
