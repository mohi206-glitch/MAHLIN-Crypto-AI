package com.mahlin.crypto;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.Build;
import java.util.*;

public class RiskJob extends JobService {
    static final int ID=7821;
    static final String CHANNEL="market_risk";
    static boolean schedule(Context c){
        JobScheduler js=(JobScheduler)c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if(js==null)return false;
        return js.schedule(new JobInfo.Builder(ID,new ComponentName(c,RiskJob.class))
          .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(15*60*1000L).build())==JobScheduler.RESULT_SUCCESS;
    }
    static void cancel(Context c){((JobScheduler)c.getSystemService(Context.JOB_SCHEDULER_SERVICE)).cancel(ID);}
    static void channel(Context c){
        if(Build.VERSION.SDK_INT>=26)((NotificationManager)c.getSystemService(NOTIFICATION_SERVICE))
            .createNotificationChannel(new NotificationChannel(CHANNEL,"MAHLIN | هشدار ریسک",NotificationManager.IMPORTANCE_DEFAULT));
    }
    private Thread worker;
    @Override public boolean onStartJob(JobParameters p){
        worker=new Thread(()->{
            boolean retry=false;
            try {
                SharedPreferences state=WatchSettings.prefs(this);
                if(!state.getBoolean("risk",false))return;
                state.edit().putLong("lastAttempt",System.currentTimeMillis()).putString("checkState","در حال بررسی").apply();
                Market.Snapshot s=Market.binance();
                SharedPreferences prefs=getSharedPreferences("alerts",MODE_PRIVATE);
                ArrayList<String> alerts=new ArrayList<>();
                long now=System.currentTimeMillis();long deadline=android.os.SystemClock.elapsedRealtime()+120000;int checked=0, failed=0;
                for(String coin:WatchSettings.watch(this)){
                    if(Thread.currentThread().isInterrupted())return;
                    if(android.os.SystemClock.elapsedRealtime()>deadline){failed++;continue;}
                    Market.Quote q=s.byBase.get(coin);if(q==null||!q.fresh(now)){failed++;continue;}
                    boolean risk=q.change<=-WatchSettings.drop(this);
                    String reason=risk?"افت ۲۴ساعته "+String.format(Locale.US,"%.1f%%",q.change):"";
                    try{Indicators.Result r=Market.technical(q.symbol,"1h");checked++;
                        if(r.risk>=5){risk=true;reason+=(reason.isEmpty()?"":"؛ ")+"ضعف تکنیکال ۱ساعته "+r.risk+"/7";}
                    }catch(Exception e){if(Thread.currentThread().isInterrupted()) return;failed++;}
                    if(risk && (now<prefs.getLong("last_"+coin,0)||now-prefs.getLong("last_"+coin,0)>=4*3600000L)){
                        alerts.add(coin+" | "+reason);
                    }
                }
                if(Thread.currentThread().isInterrupted()||!state.getBoolean("risk",false))return;
                state.edit().putLong("lastCheck",System.currentTimeMillis())
                    .putString("checkState","تحلیل موفق: "+checked+" | ناقص یا ناموجود: "+failed)
                    .putString("lastFindings",alerts.isEmpty()?(failed>0?"بررسی ناقص؛ مورد تأییدشده تازه‌ای نیست":"مورد تازه‌ای برای اعلان نیست"):android.text.TextUtils.join("\n",alerts)).apply();
                if(!alerts.isEmpty()&&!Thread.currentThread().isInterrupted()){
                    channel(this);
                    if(Build.VERSION.SDK_INT<33||checkSelfPermission("android.permission.POST_NOTIFICATIONS")==android.content.pm.PackageManager.PERMISSION_GRANTED){
                        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
                        if(Build.VERSION.SDK_INT<24||nm.areNotificationsEnabled()){
                            PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                            Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
                            StringBuilder text=new StringBuilder();for(String a:alerts)text.append(a).append("\n");
                            b.setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle("MAHLIN | هشدار ضعف بازار")
                             .setContentText(alerts.get(0)).setStyle(new Notification.BigTextStyle().bigText(text+"\nبایننس • نشانه ریسک، نه پیش‌بینی قطعی"))
                             .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(pi);
                            nm.notify(7822,b.build());
                            state.edit().putLong("lastNotification",now).apply();
                            SharedPreferences.Editor ed=prefs.edit();for(String a:alerts)ed.putLong("last_"+a.substring(0,a.indexOf(" | ")),now);ed.apply();
                        }
                    }
                }
            }catch(Exception e){retry=true;if(!Thread.currentThread().isInterrupted())WatchSettings.prefs(this).edit().putString("checkState","خطا: "+MainActivity.message(e)).apply();}
            finally { if(!Thread.currentThread().isInterrupted()) jobFinished(p,retry); }
        });
        worker.start();return true;
    }
    @Override public boolean onStopJob(JobParameters p){if(worker!=null)worker.interrupt();return true;}
}

