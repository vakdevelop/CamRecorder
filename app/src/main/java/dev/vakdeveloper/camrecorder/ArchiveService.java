package dev.vakdeveloper.camrecorder;

import android.app.*;
import android.content.*;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import java.io.*;
import java.time.LocalDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Separate foreground lifetime so Stop can release the cameras while the last MP4 is copied. */
public final class ArchiveService extends Service {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r ->
            new Thread(r, "USB archive"));
    private static final String CHANNEL = "video-archive";
    private static final int ID = 5;
    private static volatile String status = "";
    static final String BACKUP_KEY="copyIncidentsToUsb";
    // Recheck once on cold start, each mount, a new HU incident or an explicit opt-in.
    private static final java.util.concurrent.atomic.AtomicLong backupRevision=new java.util.concurrent.atomic.AtomicLong(1);
    private static volatile long checkedRevision;
    private static File checkedRoot;
    static void invalidateBackup() { backupRevision.incrementAndGet(); }

    private static boolean backupEnabled(SharedPreferences prefs) {
        return prefs.getBoolean(BACKUP_KEY,true);
    }

    private void backup(VideoArchive archive, ArchiveDirectory usb, SharedPreferences prefs,
                        VideoArchive.Progress progress) {
        if(!(usb instanceof ArchiveDirectory.Direct) || !backupEnabled(prefs)) return;
        File root=((ArchiveDirectory.Direct)usb).path();
        long revision=backupRevision.get();
        if(revision==checkedRevision && root.equals(checkedRoot)) return;
        boolean en=UiLanguage.english();
        String prefix=en?"Incidents · HU → USB":"Происшествия · ГУ → USB";
        java.util.function.BooleanSupplier active=()->revision==backupRevision.get() && backupEnabled(prefs);
        int[] seen={0};
        try {
            int copied=archive.backupIncidents(active,(index,total,verify)->{
                seen[0]=total;
                String phase=verify?(en?"Checking":"Проверка"):(en?"Copying":"Копирование");
                progress.show(prefix+" · "+phase+" "+index+"/"+total);
            });
            if(!active.getAsBoolean()) return;
            checkedRoot=root;
            checkedRevision=revision;
            if(seen[0]==0) return;
            String result=prefix+(en?" · copied ":" · скопировано ")+copied+
                    (en?" · already on USB ":" · уже на USB ")+(seen[0]-copied)+" · SHA-256 OK";
            prefs.edit().putString("lastIncidentBackup",result).apply();
            incidentStatus(result,10000);
        } catch(IOException | RuntimeException e) {
            if(!active.getAsBoolean() || running!=null || VideoArchive.hasIncident(new ClipStore(this).internal())) return;
            String result=prefix+(en?" · backup paused · ":" · копирование отложено · ")+HardwareDiagnostics.error(e);
            prefs.edit().putString("lastIncidentBackup",result).apply();
            incidentStatus(result,30000);
            Log.w("CamRecorder",result,e);
        }
    }
    private static final IncidentNotice incidentNotice=new IncidentNotice();
    static String displayStatus() {
        return incidentNotice.display(status.isEmpty()?"Проверка архива":status,android.os.SystemClock.elapsedRealtime());
    }
    static void incidentStatus(String message,long ttl) {
        incidentNotice.set(message,android.os.SystemClock.elapsedRealtime(),ttl);
    }
    static void incidentError(Context app,String reason) {
        String message="Ошибка сохранения происшествия · "+reason;
        incidentStatus(message,30000);
        app.getSharedPreferences("recorder",MODE_PRIVATE).edit().putString("lastIncident",message).apply();
    }
    private static volatile boolean transferring;
    static void incidentTask(Runnable task) { IO.execute(task); }
    static boolean busy() { return transferring; }

    private static volatile ManualTransfer running;
    static ManualTransfer transferAll(Context context,boolean reverse,String only) {
        ManualTransfer existing=running;
        if(existing!=null) return existing;
        ManualTransfer job=new ManualTransfer(reverse,only);
        running=job;
        try {
            context.startForegroundService(new Intent(context,ArchiveService.class).putExtra("all",true));
        } catch (RuntimeException e) { running=null; throw e; }
        return job;
    }

    private static final class MountedVolume implements ManualTransfer.Volume {
        private final Context context;
        private String id;
        MountedVolume(Context context) { this.context=context; }
        private RecorderStorage.Drive drive() {
            for(RecorderStorage.Drive d:RecorderStorage.drives(context)) {
                if(d.volumeId==null || (id!=null && !id.equals(d.volumeId))) continue;
                id=d.volumeId;
                return d;
            }
            return null;
        }
        public boolean present() { return drive()!=null; }
        public File open() throws IOException {
            RecorderStorage.Drive d=drive();
            return d==null?null:RecorderStorage.openRecords(d,false).path();
        }
        public void pause(long ms) { android.os.SystemClock.sleep(ms); }
    }

    static void transfer(Context context,String name,boolean sample) {
        context.startForegroundService(new Intent(context,ArchiveService.class)
                .putExtra("moveClip",name).putExtra("sample",sample));
    }

    static void kick(Context context) {
        try {
            context.startForegroundService(new Intent(context, ArchiveService.class));
        } catch (RuntimeException e) {
            status = "Перенос отложен · " + HardwareDiagnostics.error(e);
            if (VideoArchive.hasIncident(new ClipStore(context).internal())) incidentError(context,HardwareDiagnostics.error(e));
            Log.w("CamRecorder", status, e);
        }
    }

    static void retry(Context context) {
        if(transferring) return;
        File dir=new File(context.getFilesDir(),"clips");
        if(VideoArchive.pending(dir) || (checkedRevision!=backupRevision.get()
                && backupEnabled(context.getSharedPreferences("recorder",MODE_PRIVATE))
                && VideoArchive.incidents(dir).isDirectory() && RecorderStorage.hasMountedUsb(context))) kick(context);
    }

    public static final class Mounted extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent intent) {
            if (Intent.ACTION_MEDIA_MOUNTED.equals(intent.getAction())) {
                invalidateBackup();
                kick(c);
            }
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private Notification notice(String message) {
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(UiLanguage.show("CamRecorder · архив"))
                .setContentText(UiLanguage.show(message)).setOnlyAlertOnce(true).setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 5, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, UiLanguage.show("Перенос на USB"),
                NotificationManager.IMPORTANCE_LOW));
        transferring = true;
        String selected=intent==null?null:intent.getStringExtra("moveClip");
        boolean all=intent!=null && intent.getBooleanExtra("all",false);
        ManualTransfer job=all?running:null;
        boolean sample=selected!=null && intent.getBooleanExtra("sample",false);
        if (selected!=null) status="Перенос на USB";
        startForeground(ID, notice("Проверка архива"));
        IO.execute(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            Context app = getApplicationContext();
            SharedPreferences prefs = app.getSharedPreferences("recorder", MODE_PRIVATE);
            try {
                ClipStore store = new ClipStore(app);
                if (job==null && selected==null && running!=null) return;
                if (job!=null) job.stage="Проверка архива ГУ";
                store.recover();
                VideoArchive.Progress progress=new VideoArchive.Progress() {
                    public void show(String message) {
                        status=message;
                        manager.notify(ID,notice(message));
                    }
                    public void beforeTransfer(VideoArchive archive,ArchiveDirectory destination) {
                        backup(archive,destination,prefs,this);
                    }
                    public void saved(boolean local,int count,String folder) {
                        if(local) invalidateBackup();
                        String location=local?(UiLanguage.english()?"HU":"ГУ"):"USB";
                        String text=(UiLanguage.english()?"Incident saved · ":"Происшествие сохранено · ")+location+
                                (UiLanguage.english()?" · files ":" · файлов ")+count;
                        incident(text,true);
                        prefs.edit().putString("lastIncident",text+" · "+folder).apply();
                    }
                    public void incident(String message,boolean done) {
                        incidentStatus(message,done?10000:0);
                        if(done) prefs.edit().putString("lastIncident",message).apply();
                        manager.notify(ID,notice(message));
                    }
                };
                if(VideoArchive.hasLocalRequest(store.internal()) &&
                        !VideoArchive.forDestination(store.internal(),null,VideoArchive.DEFAULT_DAYS,
                                LocalDateTime.now(),progress).saveLocalIncidents()) {
                    if(job!=null || selected!=null) throw new IOException("Приоритет у происшествия");
                    return;
                }
                if (job!=null) {
                    status=job.run(store.internal(),store.samples(),new MountedVolume(app));
                    return;
                }
                ArchiveDirectory usb=destination(app);
                if(usb==null) checkedRoot=null;
                UsbRecording.recover(app,usb);
                if (selected!=null) {
                    File local=sample?store.samples():store.internal();
                    VideoArchive.forDestination(local,usb,VideoArchive.DEFAULT_DAYS,LocalDateTime.now(),s -> {})
                            .moveSelected(selected);
                    status="Ролик перенесён на USB · SHA-256 OK";
                    return;
                }
                VideoArchive.forDestination(store.internal(), usb, prefs.getInt("days", VideoArchive.DEFAULT_DAYS),
                        LocalDateTime.now(), progress).yieldToManual(() -> running!=null).run();
            } catch (Exception e) {
                if (selected==null && !all && VideoArchive.hasIncident(new ClipStore(app).internal())) {
                    status=RecorderStorage.hasMountedUsb(app)?"USB подключён":"Ожидание USB";
                    incidentError(app,HardwareDiagnostics.error(e));
                } else status = (selected==null && !all?"Перенос отложен · ":"Ошибка переноса · ") + HardwareDiagnostics.error(e);
                Log.w("CamRecorder", status, e);
            } finally {
                prefs.edit().putString("lastArchive", status).apply();
                String result=status;
                if (job!=null) {
                    prefs.edit().putString("lastBatch",LocalDateTime.now()+" · "+job.stage+
                            " · попыток переноса "+job.attempts+" · файлов "+job.done+"/"+job.total+" · "+result).apply();
                    job.result=result;
                    running=null;
                    if(backupEnabled(prefs) && checkedRevision!=backupRevision.get()) kick(app);
                }
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (selected!=null) android.widget.Toast.makeText(app,UiLanguage.show(result),
                            android.widget.Toast.LENGTH_LONG).show();
                    if (stopSelfResult(id)) transferring = false;
                });
            }
        });
        return all?START_NOT_STICKY:START_REDELIVER_INTENT;
    }

    static ArchiveDirectory destination(Context app) throws IOException {
        if (!((RecorderApp)app.getApplicationContext()).accessProbe()) return recordsDestination(app);
        if (UsbFolder.configured(app)) return UsbFolder.destination(app);
        String reason = null;
        for (RecorderStorage.Drive drive : RecorderStorage.drives(app)) {
            for (File path : drive.paths) {
                String probe = RecorderStorage.probe(path,drive.root);
                if (RecorderStorage.VERIFIED.equals(probe)) return new ArchiveDirectory.Direct(path);
                if (reason == null || path.isDirectory()) reason = probe;
            }
            if (reason == null) reason = "каталог недоступен";
        }
        if (reason != null) throw new IOException("USB · " + reason + " · откройте настройку USB");
        return null;
    }

    private static ArchiveDirectory recordsDestination(Context app) throws IOException {
        IOException failure=null;
        for (RecorderStorage.Drive drive:RecorderStorage.drives(app)) {
            try {
                return RecorderStorage.openRecords(drive);
            } catch (IOException e) {
                if (failure==null) failure=e;
            }
        }
        if (failure!=null) throw failure;
        if (RecorderStorage.hasMountedUsb(app)) throw new IOException("Флешка доступна только для чтения");
        return null;
    }
}
