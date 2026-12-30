package dev.vakdeveloper.camrecorder;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.os.*;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.vakdeveloper.camrecorder.UiLanguage.show;

public final class MainActivity extends Activity implements SurfaceHolder.Callback {
    static final String CONFIRM_STOP="dev.vakdeveloper.camrecorder.CONFIRM_STOP";
    private AlertDialog stopPrompt;
    private static final int GPS_PERMISSION=411;
    private static final int USB_PERMISSIONS_SETTINGS=410;
    private static final int BG=RecorderStyle.BG, PANEL=RecorderStyle.PANEL, TEXT=RecorderStyle.TEXT;
    private static final int ACCENT=RecorderStyle.PRIMARY, DIM=0xffa2b8bf, STOP=RecorderStyle.DANGER;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private RecordingService service;
    private TextView status, hint, archiveStatus;
    private Button toggle, incident, settings, source;
    private SurfaceView view;
    private final List<CameraInputs.Choice> options=new ArrayList<>();
    private int selected;
    private Dialog diagnosticDialog;
    private String pendingReport;
    private String pendingUsbReport;
    private Runnable afterStorage;
    private final ServiceConnection connection=new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name,IBinder binder) {
            service=((RecordingService.LocalBinder)binder).service();
            surfaceCreated(view.getHolder());
            if (!service.active()) BootReceiver.resumeAuto(MainActivity.this);
            update();
        }
        @Override public void onServiceDisconnected(ComponentName name) { service=null; }
    };
    private final Runnable poll=new Runnable() {
        @Override public void run() { update(); ui.postDelayed(this,400); }
    };
    int dp(int v) { return Math.round(v*getResources().getDisplayMetrics().density); }
    TextView label(String s,int size,int color) {
        TextView v=new TextView(this); v.setText(show(s)); RecorderStyle.text(v,size); v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL); return v;
    }
    private void tint(Button b,int color) {
        RecorderStyle.action(b,color);
        b.setPadding(dp(14),dp(5),dp(14),dp(5));
    }
    Button button(String title,View.OnClickListener click) {
        Button b=RecorderStyle.button(this,PANEL); b.setText(show(title));
        b.setPadding(dp(14),dp(5),dp(14),dp(5)); b.setOnClickListener(click);
        return b;
    }
    LinearLayout.LayoutParams flex(int w,int h,float weight) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h,weight); p.setMargins(dp(4),dp(4),dp(4),dp(4)); return p;
    }
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(UiLanguage.localized(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state!=null) {
            pendingReport=state.getString("pendingReport");
            pendingUsbReport=state.getString("pendingUsbReport");
        }
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG); root.setPadding(dp(12),dp(6),dp(12),dp(8));
        LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        status=label("Подключение…",RecorderStyle.BODY,DIM);
        status.setMaxLines(2);
        source=button("Камера",v -> choose());
        top.addView(source,flex(-2,-2,0)); top.addView(status,flex(0,-2,1));
        root.addView(top);
        FrameLayout monitor=new FrameLayout(this); monitor.setBackgroundColor(0xff050a0e);
        view=new SurfaceView(this); view.getHolder().addCallback(this);
        monitor.addView(view,new FrameLayout.LayoutParams(-1,-1));
        hint=label("",RecorderStyle.BODY,DIM); hint.setGravity(Gravity.CENTER); hint.setPadding(dp(18),0,dp(18),0);
        hint.setBackgroundColor(0xff0b1318); monitor.addView(hint,new FrameLayout.LayoutParams(-1,-1));
        root.addView(monitor,flex(-1,0,1));
        archiveStatus=label("",RecorderStyle.BODY,DIM);
        archiveStatus.setMaxLines(2);
        archiveStatus.setPadding(dp(6),0,dp(6),0);
        root.addView(archiveStatus);
        HorizontalScrollView actions=new HorizontalScrollView(this); actions.setFillViewport(true);
        LinearLayout row=new LinearLayout(this); actions.addView(row);
        toggle=RecorderStyle.recordingToggle(this);
        toggle.setPadding(dp(14),dp(5),dp(14),dp(5));
        toggle.setText(show(startLabel()));
        toggle.setOnClickListener(v -> toggle());
        incident=button("Происшествие",v -> {
            ArchiveService.incidentStatus("Происшествие · подготовка копии…",10000);
            java.time.LocalDateTime at=java.time.LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
            IncidentRequest event=IncidentRequest.begin(at,true);
            try {
                startService(new Intent(this,RecordingService.class).setAction(RecordingService.SAVE)
                        .putExtra("incidentAt",at.toString()));
            } catch(RuntimeException e) {
                event.release();
                ArchiveService.incidentError(this,HardwareDiagnostics.error(e));
                return;
            }
            incidentPeriod=IncidentDialogs.period(this,event,service!=null && service.recording());
            update();
        });
        tint(incident,STOP);
        settings=button("Настройки",v -> RecorderDialogs.settings(this));
        for (Button b:new Button[]{toggle,incident,settings,button("Архив",v -> RecorderDialogs.archive(this)),
                button(probe()?"Доступ ГУ":"Диагностика",v -> diagnostics())}) row.addView(b,flex(-2,-1,1));
        root.addView(actions); setContentView(root);
        refresh();
        if (probe()) {
            if (state==null) ui.post(() -> { if (!isFinishing() && !isDestroyed() && diagnosticDialog==null) diagnostics(); });
        } else if (!UiLanguage.selected(this)) {
            new RecorderDialogBuilder(this).setTitle(show("Язык приложения · App language"))
                .setItems(new String[]{"Русский","English"},(dialog,item) -> changeLanguage(item == 1))
                .setCancelable(false).show();
        } else if (!allowed() && (state==null || state.getBoolean("languageChanged"))) {
            requestCamera();
        } else if (state==null && Build.VERSION.SDK_INT>=33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);
        } else if (allowed() && state==null) applyGps(false);
    }

    boolean foreground;
    @Override protected void onPause(){ foreground=false; AppUpdates.paused(this); super.onPause(); }
    @Override protected void onResume() {
        foreground=true;
        super.onResume();
        AppUpdates.resumed(this);
        if(CONFIRM_STOP.equals(getIntent().getAction())) {
            getIntent().setAction(null);
            if(BootReceiver.enabled(this)) confirmStop();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    private boolean languageChanged;

    void changeLanguage(boolean english) {
        if (UiLanguage.selected(this) && UiLanguage.english()==english) return;
        if (!UiLanguage.select(this,english)) {
            Toast.makeText(this,english?"Could not save the language":"Не удалось сохранить язык",Toast.LENGTH_LONG).show();
            return;
        }
        languageChanged=true;
        if (service!=null) service.refreshNotification();
        recreate();
    }

    void applyWarp() { if (service!=null) service.refreshWarp(); }
    void applySpeed() {
        if (service!=null) service.refreshSpeed();
    }
    void applyGps(boolean manual) {
        if (probe()) return;
        SharedPreferences prefs=getSharedPreferences("recorder",MODE_PRIVATE);
        if (service!=null) service.refreshGps();
        if (!prefs.getBoolean(GpsOverlay.KEY,true) || GpsOverlay.allowed(this) ||
                (!manual && prefs.getBoolean("gpsAsked",false))) return;
        try {
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION},GPS_PERMISSION);
            prefs.edit().putBoolean("gpsAsked",true).apply();
        } catch (RuntimeException e) { gpsDenied(); }
    }
    private void gpsDenied() {
        Toast.makeText(this,show("Нет доступа к точному местоположению. Вместо координат будут прочерки."),Toast.LENGTH_LONG).show();
    }
    private boolean probe() { return ((RecorderApp)getApplication()).accessProbe(); }
    private boolean allowed() { return checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED; }
    private void requestCamera() {
        String[] permissions=Build.VERSION.SDK_INT>=33 ? new String[]{Manifest.permission.CAMERA,Manifest.permission.POST_NOTIFICATIONS} : new String[]{Manifest.permission.CAMERA};
        requestPermissions(permissions,1);
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results) {
        super.onRequestPermissionsResult(code,names,results);
        if (code==GPS_PERMISSION) {
            if (!GpsOverlay.allowed(this)) gpsDenied();
            if (service!=null) service.refreshGps();
            return;
        }
        if ((code==1 || code==2) && allowed()) applyGps(false);
        if (code==44) { diagnostics(); return; }
        if (code==3) {
            Runnable task=afterStorage;
            afterStorage=null;
            if (task!=null && !isFinishing() && !isDestroyed()) task.run();
        } else {
            refresh();
            if (code==1 && allowed()) BootReceiver.resumeAuto(this);
        }
    }
    private void withStorage(Runnable task) {
        if (!probe() || !RecorderStorage.legacy() || RecorderStorage.shared(this)) { task.run(); return; }
        if (afterStorage!=null) return;
        afterStorage=task;
        try {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,Manifest.permission.WRITE_EXTERNAL_STORAGE},3);
        } catch (RuntimeException e) {
            afterStorage=null;
            task.run();
        }
    }
    private void refresh() {
        options.clear();
        if (H9Camera.supported()) options.add(new CameraInputs.Choice(Collections.singletonList("H9")));
        try { options.addAll(CameraInputs.choices(getSystemService(CameraManager.class))); }
        catch (CameraAccessException | RuntimeException e) { android.util.Log.w("CamRecorder","Camera list",e); }
        String last=getSharedPreferences("recorder",MODE_PRIVATE).getString("source","");
        selected=0;
        for (int i=0;i<options.size();i++) if (options.get(i).toString().equals(last)) selected=i;
        source.setText(show(options.isEmpty()?"Обновить камеры":options.get(selected).toString()));
        update();
    }
    private void choose() {
        refresh();
        if (options.isEmpty()) { diagnostics(); return; }
        String[] labels=new String[options.size()];
        for(int i=0;i<labels.length;i++) labels[i]=show(options.get(i).toString());
        new RecorderDialogBuilder(this).setTitle(show("Источник видео")).setSingleChoiceItems(labels,selected,(d,i) -> {
            selected=i; source.setText(labels[i]);
            getSharedPreferences("recorder",MODE_PRIVATE).edit().putString("source",options.get(i).toString()).apply();
            d.dismiss(); update();
        }).show();
    }
    boolean captureActive() { return service!=null && service.active(); }

    private String startLabel() {
        return BootReceiver.supported(this)?"Включить автозапись":"Начать запись";
    }

    private void enableAuto() {
        SharedPreferences prefs=getSharedPreferences("recorder",MODE_PRIVATE);
        boolean first=!prefs.getBoolean("autoNoticeShown",false);
        prefs.edit().putBoolean("gwmAuto",true).remove("source").apply();
        refresh();
        BootReceiver.resumeAuto(this);
        if(first) {
            Toast notice=Toast.makeText(this,show("Автозапись включена. Запись будет начинаться при каждом включении зажигания, даже после перезагрузки ГУ."),Toast.LENGTH_LONG);
            notice.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,0,dp(104));
            notice.show();
            prefs.edit().putBoolean("autoNoticeShown",true).apply();
        }
    }

    private void confirmStop() {
        if(stopPrompt!=null && stopPrompt.isShowing()) return;
        stopPrompt=new RecorderDialogBuilder(this).destructive()
                .setTitle(show("Отключить автозапись?"))
                .setMessage(show("Если запись идёт, текущий ролик сохранится. В следующих поездках запись не начнётся, пока вы снова не включите автозапись."))
                .setNegativeButton(show("Отмена"),null)
                .setPositiveButton(show("Отключить"),(d,i)->{
                    if(BootReceiver.enabled(this)) send(RecordingService.STOP);
                }).show();

    }
    private void toggle() {
        if (service==null) return;
        if (service.active()) {
            if (service.testing()) service.stopCheck();
            else if (service.automatic()) confirmStop();
            else send(RecordingService.STOP);
            return;
        }
        if (!allowed()) { requestCamera(); return; }
        if (BootReceiver.supported(this)) { enableAuto(); return; }
        if (options.isEmpty()) { refresh(); if (options.isEmpty()) { diagnostics(); return; } }
        startVideo();
    }
    private void startVideo() {
        if (service==null || service.active() || options.isEmpty()) return;
        if (!allowed()) { requestCamera(); return; }
        Intent intent=new Intent(this,RecordingService.class).setAction(RecordingService.START)
            .putStringArrayListExtra("ids",options.get(selected).ids);
        startForegroundService(intent);
    }
    private void test(Dialog dialog,boolean sample) {
        if (service==null || service.active() || options.isEmpty()) return;
        if (!allowed()) { requestCamera(); return; }
        dialog.dismiss();
        service.check(new ArrayList<>(options.get(selected).ids),sample);
        update();
    }
    private AlertDialog incidentPeriod;
    private void send(String action) {
        startService(new Intent(this,RecordingService.class).setAction(action));
    }
    private void update() {
        boolean busy=service!=null && service.active(), rec=service!=null && service.recording();
        String info=service==null?"Подключение…":service.status();
        String line=busy && service.automatic() && !rec ? "Автозапись · GWM Adapter" : info.split("\n",2)[0];
        if(!allowed() && !busy) line=UiLanguage.english()?"Camera permission required":"Нет доступа к камере";
        line=show(line);
        if (!line.contentEquals(status.getText())) status.setText(line);
        status.setTextColor(rec?ACCENT:DIM);
        toggle.setEnabled(service!=null);
        String action=busy?(service.automatic()?"Отключить автозапись":"Остановить"):allowed()?startLabel():"Разрешить камеру";
        action=show(action);
        toggle.setActivated(busy);
        if (!action.contentEquals(toggle.getText())) toggle.setText(action);
        SharedPreferences prefs=getSharedPreferences("recorder",MODE_PRIVATE);
        String progress=show(ArchiveService.displayStatus());
        if (!progress.contentEquals(archiveStatus.getText())) archiveStatus.setText(progress);
        boolean canReport=service!=null && !service.testing();
        incident.setEnabled(canReport); incident.setAlpha(canReport?1f:0.45f);
        source.setEnabled(!busy); hint.setVisibility(rec || (busy && info.equals("Проверка · кадры получены"))?View.GONE:View.VISIBLE);
        if (busy) hint.setText(show(info));
        else if (!allowed()) hint.setText(show("Разрешите доступ к камере для записи видео"));
        else if (options.isEmpty()) hint.setText(show("Нет доступных видеовходов. Откройте диагностику."));
        else if (!info.equals("Готов к записи") && !info.equals("Запись остановлена")) hint.setText(show(info));
        else hint.setText(show("Ролики по "+prefs.getInt("segmentMinutes",5)+" мин · хранение на USB "+
            prefs.getInt("days",VideoArchive.DEFAULT_DAYS)+" дн.\nПосле запуска можно свернуть приложение"));
    }
    private void diagnostics() {
        if (isFinishing() || isDestroyed()) return;
        if (stopPrompt!=null) stopPrompt.dismiss();
        if (diagnosticDialog!=null) diagnosticDialog.dismiss();
        Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
        diagnosticDialog=dialog;
        dialog.setOnDismissListener(d -> { if (diagnosticDialog==dialog) diagnosticDialog=null; });
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundColor(BG); body.setPadding(dp(12),dp(6),dp(12),dp(8));
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(probe()?"Доступ ГУ · 0.4":"Диагностика",RecorderStyle.TITLE,TEXT),flex(0,-2,1));
        if (probe()) header.addView(button("Разрешения",v -> ((RecorderApp)getApplication()).permissions(this)),flex(-2,-2,0));
        header.addView(button("Обновить",v -> diagnostics()),flex(-2,-2,0));
        header.addView(RecorderStyle.close(this,v -> dialog.dismiss()),flex(-2,-2,0));
        body.addView(header);
        TextView detail=label("Проверяю оборудование ГУ…",RecorderStyle.BODY,TEXT);
        detail.setTextIsSelectable(true);
        detail.setPadding(dp(16),dp(12),dp(16),dp(12));
        detail.setLineSpacing(dp(3),1f);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(0xff0b1318); scroll.addView(detail);
        body.addView(scroll,flex(-1,0,1));
        HorizontalScrollView actions=new HorizontalScrollView(this);
        actions.setFillViewport(true);
        LinearLayout row=new LinearLayout(this); actions.addView(row);
        Button speed=button("Скорость USB",v -> checkUsbSpeed(dialog));
        speed.setEnabled(false);
        if (!probe()) row.addView(speed,flex(-2,-1,1));
        if ((service==null || !service.active()) && !options.isEmpty()) {
            row.addView(button("Камеры · 15 с",v -> test(dialog,false)),flex(-2,-1,1));
            row.addView(button("MP4 в ГУ · 10 с",v -> test(dialog,true)),flex(-2,-1,1));
        }
        Button usb=button("TXT на USB",null);
        tint(usb,ACCENT);
        Button local=button("TXT в ГУ",null);
        Button save=button("Сохранить как…",null);
        Button copy=button("Копировать",null);
        for (Button b:new Button[]{usb,local,save,copy}) {
            b.setEnabled(false); b.setAlpha(.45f); row.addView(b,flex(-2,-1,1));
        }
        body.addView(actions); dialog.setContentView(body); dialog.show();
        String selectedName=options.isEmpty()?"нет доступных источников":options.get(selected).toString();
        HardwareDiagnostics.scan(this,selectedName,service==null?"нет связи с записью":service.status(),report -> {
            if (!dialog.isShowing() || isDestroyed()) return;
            String screen=show(report);
            GpsOverlay gps=((RecorderApp)getApplication()).lastGps;
            if (gps!=null && GpsOverlay.allowed(this)) {
                String coordinates=gps.currentText();
                String heading=HardwareDiagnostics.gpsHeading();
                if (!GpsCaption.MISSING.equals(coordinates)) screen=screen.replace(heading,heading+"\n"+coordinates);
            }
            detail.setText(highlight(screen));
            speed.setEnabled(true);
            for (Button b:new Button[]{usb,local,save,copy}) { b.setEnabled(true); b.setAlpha(1); }
            usb.setOnClickListener(v -> export(usb,report,true));
            local.setOnClickListener(v -> export(local,report,false));
            save.setOnClickListener(v -> { if (DiagnosticExport.choose(this)) pendingReport=report; });
            copy.setOnClickListener(v -> {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(show("Диагностика"),show(report)));
                Toast.makeText(this,show("Отчёт скопирован"),Toast.LENGTH_SHORT).show();
            });
        });
    }
    private void checkUsbSpeed(Dialog dialog) {
        if (captureActive() || ArchiveService.busy() || !UsbSpeedTest.running.compareAndSet(false,true)) {
            Toast.makeText(this,show("Дождитесь окончания записи, переноса или теста USB"),Toast.LENGTH_LONG).show();
            return;
        }
        Context app=getApplicationContext();
        SharedPreferences prefs=getSharedPreferences("recorder",MODE_PRIVATE);
        AlertDialog wait=new RecorderDialogBuilder(this).setTitle(show("Скорость USB"))
                .setMessage(show("Запись и проверка 16 МиБ…")).setNegativeButton(show("Скрыть"),null).show();
        new Thread(() -> {
            String result;
            String error=null;
            try {
                ArchiveDirectory usb=ArchiveService.destination(app);
                String drive=usb instanceof ArchiveDirectory.Direct?
                        ((ArchiveDirectory.Direct)usb).path().getAbsolutePath()+"\n":"";
                result=drive+UsbSpeedTest.run(usb,prefs.getInt("mbps",4));
            } catch (Exception e) {
                result="Ошибка теста USB · "+HardwareDiagnostics.error(e);
                error=RecorderStorage.hasMountedUsb(app)?
                        (UiLanguage.english()?"Check USB access and free space":"Проверьте доступ к флешке и свободное место"):
                        (UiLanguage.english()?"Connect a USB drive":"Подключите флешку");
            } finally { UsbSpeedTest.running.set(false); }
            String text=HardwareDiagnostics.time(System.currentTimeMillis())+" · "+result;
            String display=error==null?show(result):error;
            prefs.edit().putString("usbSpeed",text).apply();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                boolean visible=wait.isShowing();
                wait.dismiss();
                if (!dialog.isShowing()) return;
                diagnostics();
                if (visible) new RecorderDialogBuilder(this).setTitle(show("Скорость USB"))
                        .setMessage(display).show();
            });
        },"USB speed test").start();
    }
    private void export(Button b,String report,boolean usb) {
        CharSequence title=b.getText();
        b.setEnabled(false);
        boolean before=RecorderStorage.shared(this);
        withStorage(() -> {
            b.setText(show("Сохранение…"));
            java.util.function.Consumer<String> done=message -> runOnUiThread(() -> {
                b.setEnabled(true);
                b.setText(title);
                if (message==null || isFinishing() || isDestroyed()) return;
                AlertDialog.Builder result=new RecorderDialogBuilder(this).setTitle(show("Экспорт диагностики"))
                    .setMessage(show(message));
                if (probe() && usb && !message.startsWith("Отчёт сохранён"))
                    result.setNeutralButton(show("Настроить USB"),(d,i) -> chooseUsb(report));
                result.show();
            });
            if (before!=RecorderStorage.shared(this)) {
                HardwareDiagnostics.scan(this,options.isEmpty()?"нет доступных источников":options.get(selected).toString(),
                    service==null?"нет связи с записью":service.status(),updated -> {
                        if (isDestroyed() || isFinishing()) return;
                        if (usb) DiagnosticExport.toRemovable(this,updated,done);
                        else DiagnosticExport.toLocal(getApplicationContext(),updated,done);
                    });
            } else if (usb) DiagnosticExport.toRemovable(this,report,done);
            else DiagnosticExport.toLocal(getApplicationContext(),report,done);
        });
    }
    void chooseUsb(String report) {
        if (!probe()) return;
        pendingUsbReport=report;
        if (UsbFolder.configured(this)) openUsbPicker();
        else withStorage(this::checkDirectUsb);
    }

    private void checkDirectUsb() {
        new Thread(() -> {
            String failure=null;
            String path=null;
            try {
                Context app=getApplicationContext();
                ArchiveDirectory usb=ArchiveService.destination(app);
                if (usb==null) failure="Подключите флешку";
                else {
                    usb.directory("Diagnostics");
                    if (usb instanceof ArchiveDirectory.Direct) path=((ArchiveDirectory.Direct)usb).path().getPath();
                }
            } catch (java.io.IOException | RuntimeException e) {
                failure=HardwareDiagnostics.error(e);
            }
            String reason=failure;
            String readyPath=path;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (reason!=null) {
                    if ("Подключите флешку".equals(reason)) {
                        Toast.makeText(this,show(reason),Toast.LENGTH_LONG).show();
                    } else if (!UsbFolder.choose(this)) showUsbAccessHelp(reason);
                    return;
                }
                ArchiveService.kick(this);
                String report=pendingUsbReport;
                pendingUsbReport=null;
                if (report!=null) {
                    exportUsbReport(report);
                } else {
                    String message="USB готов к записи. Папка для записи доступна.";
                    if (readyPath!=null) message+="\n\n"+readyPath;
                    new RecorderDialogBuilder(this).setTitle(show("Доступ к флешке"))
                        .setMessage(show(message))
                        .setNeutralButton(show("Выбрать папку USB"),(dialog,index) -> openUsbPicker())
                        .show();
                }
            });
        },"Check USB folder").start();
    }

    private void openUsbPicker() {
        if (!UsbFolder.choose(this)) usbPickerUnavailable();
    }

    void usbPickerUnavailable() { showUsbAccessHelp(null); }

    private void showUsbAccessHelp(String reason) {
        if (isFinishing() || isDestroyed()) return;
        String message="На ГУ недоступен системный выбор папки USB.\n"
                +"Распакуйте USB-архив в корень флешки или сохраните диагностику в память ГУ.";
        if (reason!=null) message+="\n\n"+reason;
        AlertDialog.Builder help=new RecorderDialogBuilder(this).setTitle(show("Доступ к флешке"))
                .setMessage(show(message));
        if (probe() && RecorderStorage.legacy() && !RecorderStorage.shared(this)) {
            help.setNeutralButton(show("Разрешения Android"),(d,i) -> {
                Intent settingsIntent=new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package",getPackageName(),null));
                try { startActivityForResult(settingsIntent,USB_PERMISSIONS_SETTINGS); }
                catch (ActivityNotFoundException | SecurityException e) {
                    Toast.makeText(this,show("Откройте разрешения приложения в настройках ГУ"),Toast.LENGTH_LONG).show();
                }
            });
        }
        help.show();
    }

    private void exportUsbReport(String report) {
        DiagnosticExport.toRemovable(this,report,message -> runOnUiThread(() -> {
            if (message!=null && !isDestroyed() && !isFinishing()) new RecorderDialogBuilder(this)
                .setTitle(show("Экспорт диагностики")).setMessage(show(message)).show();
        }));
    }
    private void usbResult(int result, Intent data) {
        String report=pendingUsbReport;
        pendingUsbReport=null;
        if (result!=RESULT_OK || data==null) return;
        new Thread(() -> {
            try {
                String volume=UsbFolder.configure(getApplicationContext(),data);
                ArchiveService.kick(getApplicationContext());
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    Toast.makeText(this,show(volume+" · папки созданы, доступ сохранён"),Toast.LENGTH_LONG).show();
                    if (report!=null) exportUsbReport(report);
                });
            } catch (java.io.IOException | RuntimeException e) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    new RecorderDialogBuilder(this).setTitle(show("Доступ к флешке"))
                        .setMessage(show(HardwareDiagnostics.error(e))).show();
                });
            }
        },"Configure USB folder").start();
    }

    private SpannableString highlight(String report) {
        SpannableString text=new SpannableString(report);
        int start=0;
        for (String line:report.split("\n")) {
            if (!line.isEmpty() && line.equals(line.toUpperCase(Locale.ROOT)) && !line.equals(line.toLowerCase(Locale.ROOT)))
                text.setSpan(new ForegroundColorSpan(ACCENT),start,start+line.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start+=line.length()+1;
        }
        return text;
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("languageChanged",languageChanged);
        out.putString("pendingReport",pendingReport);
        out.putString("pendingUsbReport",pendingUsbReport);
    }
    @Override protected void onDestroy() {
        if (stopPrompt!=null) stopPrompt.dismiss();
        if (diagnosticDialog!=null) diagnosticDialog.dismiss();
        super.onDestroy();
    }
    @Override protected void onStart() {
        super.onStart(); AppUpdates.started(this); ArchiveService.kick(this); bindService(new Intent(this,RecordingService.class),connection,BIND_AUTO_CREATE); ui.post(poll);
    }
    @Override protected void onStop() {
        if(incidentPeriod!=null) { incidentPeriod.dismiss(); incidentPeriod=null; }
        AppUpdates.stopped(this);
        ui.removeCallbacks(poll);
        if (service!=null) { service.stopCheck(); service.preview(null); }
        unbindService(connection); service=null; super.onStop();
    }
    @Override public void surfaceCreated(SurfaceHolder h) { if (service!=null && h.getSurface().isValid()) service.preview(h.getSurface()); }
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int height) { surfaceCreated(h); }
    @Override public void surfaceDestroyed(SurfaceHolder h) { if (service!=null) service.preview(null); }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==USB_PERMISSIONS_SETTINGS) {
            if (probe() && RecorderStorage.shared(this)) checkDirectUsb();
        } else if (request==UsbFolder.REQUEST) {
            usbResult(result,data);
        } else if (request==DiagnosticExport.REQUEST) {
            if (result==RESULT_OK && data!=null && data.getData()!=null && pendingReport!=null)
                DiagnosticExport.toDocument(this,data.getData(),pendingReport);
            pendingReport=null;
        } else RecorderDialogs.exportResult(this,request,result,data);
    }
}
