package com.mediadownloader.android;

import android.app.*;
import android.content.*;
import android.os.*;
import com.mediadownloader.core.Rules;
import java.util.*;
import java.util.concurrent.*;

public final class DownloadService extends Service {
    static final String ACTION_RUN="com.mediadownloader.android.RUN",ACTION_STOP="com.mediadownloader.android.STOP",ACTION_STOP_ALL="com.mediadownloader.android.STOP_ALL";
    static final String JOB="job";
    private static final String CHANNEL="transfer";
    private MediaApp app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,CancelToken> running=new LinkedHashMap<>();
    private final ExecutorService workers=Executors.newFixedThreadPool(3);
    private boolean closing;
    private PowerManager.WakeLock wakeLock;
    private long lastNotification;
    private final Runnable notificationRefresh=()->{if(!closing&&!running.isEmpty())updateNotification();};
    private final Runnable jobListener=()->{main.removeCallbacks(notificationRefresh);main.postDelayed(notificationRefresh,550);};

    @Override public void onCreate(){
        super.onCreate(); app=(MediaApp)getApplication();
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Media transfers",NotificationManager.IMPORTANCE_LOW));
        PowerManager pm=getSystemService(PowerManager.class);
        wakeLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MediaDownloader:Transfer");
        wakeLock.setReferenceCounted(false);app.jobs.subscribe(jobListener);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null){stopSelf();return START_NOT_STICKY;}
        startForeground(1001,notification());
        String action=intent.getAction();
        if(ACTION_STOP_ALL.equals(action))stopAll();
        else if(ACTION_STOP.equals(action))stopTask(intent.getStringExtra(JOB));
        pump();return START_NOT_STICKY;
    }
    @Override public IBinder onBind(Intent intent){return null;}

    private void pump(){
        if(closing)return;
        try{
            while(running.size()<app.settings.parallel()){
                Job job=app.jobs.claimNext();if(job==null)break;
                CancelToken token=new CancelToken();running.put(job.id,token);
                if(!wakeLock.isHeld())wakeLock.acquire(6*60*60*1000L);
                workers.execute(()->{
                    try{new DownloadEngine(app).run(job,token);}
                    finally{main.post(()->{running.remove(job.id);pump();});}
                });
            }
        }catch(Exception e){app.diagnostics.event("service.queue_failure");}
        if(running.isEmpty()){
            releaseWakeLock();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
        }else updateNotification();
    }
    private Notification notification(){
        Intent open=new Intent(this,MainActivity.class);
        PendingIntent tap=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,DownloadService.class).setAction(ACTION_STOP_ALL),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        String text=running.isEmpty()?"Preparing transfer":running.size()+" active transfer"+(running.size()==1?"":"s");
        Notification.Builder builder=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_status)
                .setContentTitle("Media Downloader").setContentText(text).setContentIntent(tap)
                .setOnlyAlertOnce(true).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(new Notification.Action.Builder(R.drawable.ic_status,"Stop all",stop).build());
        if(running.size()==1){
            Job job=app.jobs.get(running.keySet().iterator().next());
            if(job!=null){
                boolean indeterminate=job.kind==Rules.Kind.LIVE||job.progress==0;
                builder.setProgress(100,job.progress,indeterminate).setContentText(job.detail);
            }
        }
        return builder.build();
    }
    private void updateNotification(){
        long t=SystemClock.elapsedRealtime();
        if(t-lastNotification>500){lastNotification=t;getSystemService(NotificationManager.class).notify(1001,notification());}
    }
    private void stopTask(String id){
        if(id==null)return;
        try{
            Job job=app.jobs.get(id);if(job==null)return;
            if(job.state==Rules.State.QUEUED)app.jobs.transition(id,Rules.State.STOPPED,"Stopped before start");
            else if(job.state==Rules.State.RUNNING)app.jobs.transition(id,Rules.State.STOPPING,"Stopping");
        }catch(Exception e){app.diagnostics.event("service.stop_write_failed");}
        CancelToken t=running.get(id);if(t!=null)t.stop();
    }
    private void stopAll(){
        for(Job job:app.jobs.list())if(Rules.active(job.state))stopTask(job.id);
    }
    private void releaseWakeLock(){if(wakeLock!=null&&wakeLock.isHeld())wakeLock.release();}
    @Override public void onTimeout(int startId,int fgsType){
        closing=true;stopAll();releaseWakeLock();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        closing=true;app.jobs.unsubscribe(jobListener);for(CancelToken t:running.values())t.abort();
        workers.shutdown();releaseWakeLock();main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
