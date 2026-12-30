package dev.vakdeveloper.camrecorder;

import android.Manifest;
import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.hardware.usb.UsbManager;
import android.os.*;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Consumer;

final class HardwareDiagnostics {
    static String time(long millis) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm:ss Z",Locale.ROOT).format(new Date(millis));
    }

    static void scan(Context context, String source, String status, Consumer<String> callback) {
        Context app=context.getApplicationContext();
        View content=context instanceof android.app.Activity
                ? ((android.app.Activity)context).findViewById(android.R.id.content) : null;
        String window=content!=null && content.getWidth()>0 && content.getHeight()>0 && content.getDisplay()!=null
                ? "ID "+content.getDisplay().getDisplayId()+" · "+content.getWidth()+" × "+content.getHeight()+" px" : null;
        Handler ui=new Handler(Looper.getMainLooper());
        HandlerThread thread=new HandlerThread("Recorder hardware checks");
        thread.start();
        Handler worker=new Handler(thread.getLooper());
        worker.post(() -> {
            StringBuilder out=new StringBuilder();
            try {
                describe(app,source,status,window,out);
            } catch (RuntimeException | LinkageError e) {
                out.append("\nОшибка проверки — ").append(error(e));
            }
            Consumer<String> finish=signals -> {
                String report=signals.isEmpty() ? out.toString() :
                    "Доступ ГУ 0.4 · "+time(System.currentTimeMillis())+"\n"+signals+"\n\n"+out;
                thread.quitSafely();
                // Older saved measurements can contain Russian units even after switching languages.
                String localized=UiLanguage.english()?UiLanguage.show(report)
                        .replaceAll("(?<=\\d) с(?=\\s|$)", " s"):report;
                ui.post(() -> callback.accept(localized));
            };
            try {
                ((RecorderApp)app).inspect(worker,finish);
            } catch (RuntimeException | LinkageError e) {
                finish.accept("Ошибка проверки — "+error(e));
            }
        });
    }

    private static void screens(Context app,String window,StringBuilder out) {
        boolean en=UiLanguage.english();
        out.append(en?"\n\nDISPLAYS":"\n\nЭКРАНЫ");
        try {
            DisplayManager manager=app.getSystemService(DisplayManager.class);
            Display[] displays=manager==null?new Display[0]:manager.getDisplays();
            if(displays.length==0) out.append(en?"\nNo displays available":"\nНет доступных экранов");
            for(Display d:displays){
                out.append("\nID ").append(d.getDisplayId()).append(" · ").append(d.getName());
                if(d.getDisplayId()==Display.DEFAULT_DISPLAY) out.append(en?" · default":" · основной");
                try {
                    Display.Mode mode=d.getMode();
                    out.append(en?"\n  Active mode · ":"\n  Активный режим · ")
                       .append(mode.getPhysicalWidth()).append(" × ").append(mode.getPhysicalHeight())
                       .append(" px · ").append(String.format(Locale.ROOT,"%.2f",mode.getRefreshRate()))
                       .append(en?" Hz":" Гц");
                    DisplayMetrics metrics=new DisplayMetrics();
                    d.getRealMetrics(metrics);
                    out.append(en?"\n  System resolution · ":"\n  Разрешение системы · ")
                       .append(metrics.widthPixels).append(" × ").append(metrics.heightPixels)
                       .append(" px · ").append(metrics.densityDpi).append(" dpi");
                } catch(RuntimeException e){ out.append(" · ").append(error(e)); }
            }
        } catch(RuntimeException e){ out.append("\n").append(error(e)); }
        if(window!=null) out.append(en?"\nCamRecorder content · ":"\nОбласть приложения · ").append(window);
    }

    static String gpsHeading() { return UiLanguage.english()?"GPS COORDINATES":"КООРДИНАТЫ GPS"; }

    private static void gps(RecorderApp app,SharedPreferences prefs,StringBuilder out) {
        boolean en=UiLanguage.english();
        boolean enabled=prefs.getBoolean(GpsOverlay.KEY,true);
        boolean allowed=GpsOverlay.allowed(app);
        out.append("\n\n").append(gpsHeading())
           .append(en?"\nOverlay — ":"\nПодпись — ").append(enabled?(en?"on":"включена"):(en?"off":"выключена"))
           .append(en?"\nPrecise location — ":"\nТочное местоположение — ").append(allowed?(en?"allowed":"разрешено"):(en?"not allowed":"нет разрешения"));
        String unavailable=null;
        try {
            android.location.LocationManager manager=app.getSystemService(android.location.LocationManager.class);
            out.append(en?"\nGPS provider — ":"\nИсточник GPS — ");
            if (manager==null || !manager.getAllProviders().contains(android.location.LocationManager.GPS_PROVIDER))
                unavailable=en?"GPS unavailable":"GPS недоступен";
            else if (!manager.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER))
                unavailable=en?"GPS disabled":"GPS выключен";
            out.append(unavailable==null?(en?"enabled":"включён"):unavailable);
        } catch (RuntimeException e) { out.append(e.getClass().getSimpleName()); }
        if (!enabled) return;
        GpsOverlay gps=app.lastGps;
        if (gps==null) out.append(en?"\nNo session yet. Start recording and refresh.":"\nИзмерений ещё нет. Запустите запись и обновите отчёт.");
        else gps.describe(out,en,allowed?unavailable:(en?"no permission":"нет разрешения"));
    }

    private static void describe(Context app, String source, String status, String window, StringBuilder out) {
        SharedPreferences prefs=app.getSharedPreferences("recorder",Context.MODE_PRIVATE);
        out.append("CamRecorder");
        try {
            out.append(" ").append(app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName);
        } catch (PackageManager.NameNotFoundException ignored) { }
        out.append("  ·  ").append(time(System.currentTimeMillis()))
           .append("\nИсточник — ").append(source).append("\nСостояние — ").append(status.split("\n",2)[0]);
        screens(app,window,out);
        if (!((RecorderApp)app.getApplicationContext()).accessProbe()) {
            AppUpdates.describe(app,out);
            out.append(DvrStatus.describe(app));
            boolean en=UiLanguage.english();
            Boolean applied=((RecorderApp)app).activeWarp;
            out.append(en?"\n\nFISHEYE CORRECTION":"\n\nКОРРЕКЦИЯ РЫБЬЕГО ГЛАЗА")
               .append(en?"\nSetting — ":"\nНастройка — ")
               .append(prefs.getBoolean("warp",false)?(en?"on":"включена"):(en?"off":"выключена"))
               .append(en?"\nCurrent stream — ":"\nТекущий поток — ")
               .append(applied==null?(en?"inactive":"не запущен"):
                       applied?(en?"corrected":"с коррекцией"):(en?"original":"без коррекции"));
            out.append(en?"\n\nVEHICLE SPEED":"\n\nСКОРОСТЬ АВТОМОБИЛЯ");
            GwmSpeed speed=((RecorderApp)app).lastSpeed;
            if (!prefs.getBoolean(GwmSpeed.KEY,true)) out.append(en?"\nOverlay off":"\nПодпись выключена");
            else if (speed==null) out.append(en?"\nOverlay on · waiting for recording":"\nПодпись включена · ожидание записи");
            else speed.describe(out,en);
            gps((RecorderApp)app,prefs,out);
            out.append("\n\nЗАЖИГАНИЕ · GWM ADAPTER")
               .append("\nАвтозапись — ").append(BootReceiver.enabled(app)?"включена":"выключена")
               .append("\nGET_DATA — ").append(app.checkSelfPermission(GwmAdapter.GET)==PackageManager.PERMISSION_GRANTED?"выдано":"нет")
               .append("\nСигнал — ").append(prefs.getString("lastPower","нет данных"))
               .append("\nЗапуск — ").append(prefs.getString("lastIgnitionOn","нет"))
               .append("\nОстановка — ").append(prefs.getString("lastIgnitionStop","нет"))
               .append("\nПоследний закрытый MP4 — ").append(prefs.getString("lastClosed","нет"));
        }
        out.append("\n\nПРОВЕРКА ВИДЕО\n");
        long last=prefs.getLong("checkTime",0);
        if (last>0) out.append(time(last)).append(" · ").append(prefs.getString("checkSource","")).append("\n");
        out.append(prefs.getString("lastCheck","Проверка ещё не запускалась"));
        String counts=prefs.getString("checkFrames","");
        if (!counts.isEmpty()) out.append("\n").append(counts);
        String failure=prefs.getString("lastCaptureError","");
        if (!failure.isEmpty()) out.append("\nПоследняя ошибка — ").append(failure);
        String stage=prefs.getString("stage","");
        if (!stage.isEmpty()) out.append("\nПоследний этап — ").append(stage);
        String sample=prefs.getString("mp4Test","");
        if (!sample.isEmpty() && !sample.endsWith(prefs.getString("lastCheck","")))
            out.append("\n\nПРОБНЫЙ MP4 В ПАМЯТИ ГУ\n").append(sample);
        String fatal=RecorderApp.lastError(app);
        if (!fatal.isEmpty()) out.append("\n\nПОСЛЕДНИЙ СБОЙ JAVA\n").append(fatal);
        RecorderApp.appendEvents(out,prefs,"captureErrors","ОШИБКИ ЗАПИСИ");

        out.append("\n\nШТАТНЫЕ КАМЕРЫ H9\n").append(H9Camera.availability());
        long aisTime=prefs.getLong("aisTime",0);
        if (aisTime>0) out.append("\nСеанс от ").append(time(aisTime));
        String inputs=prefs.getString("aisInputs","");
        if (!inputs.isEmpty()) out.append("\n").append(inputs);
        out.append("\n").append(prefs.getString("hardwareReport","Сеансов QCarCam пока нет"));

        out.append("\n\nКАМЕРЫ ANDROID\nРазрешение камеры — ")
           .append(app.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
                   ? "выдано" : "не выдано");
        try {
            CameraManager manager=app.getSystemService(CameraManager.class);
            String[] ids=manager.getCameraIdList();
            out.append("\nВходов Camera2 — ").append(ids.length);
            for (String id:ids) {
                out.append("\n  ID ").append(id).append(" · ");
                try { out.append(CameraInputs.imageSize(manager.getCameraCharacteristics(id),false)); }
                catch (Exception e) { out.append(error(e)); }
            }
        } catch (Exception e) { out.append("\nCamera2 — ").append(error(e)); }

        RecorderApp.appendEvents(out,prefs,"volumeEvents","СОБЫТИЯ НАКОПИТЕЛЕЙ ANDROID");
        out.append("\n\nБуфер USB · ").append(UsbFrameWriter.GRACE_MS/1000).append(" с")
                .append(" · ").append(UsbFrameWriter.MAX_BYTES/(1024*1024)).append(" МиБ")
                .append("\nОтключений USB при записи · ").append(prefs.getLong("usbInterruptions",0))
                .append(" · восстановлено кадров ").append(prefs.getLong("usbRestoredFrames",0))
                .append(" · потеряно кадров ").append(prefs.getLong("usbLostFrames",0));
        RecorderApp.appendEvents(out,prefs,"usbRecovery","ВОССТАНОВЛЕНИЕ ЗАПИСИ USB");
        out.append("\n\nНАКОПИТЕЛИ\n");
        try { out.append(RecorderStorage.describe(app)); }
        catch (RuntimeException e) { out.append(error(e)); }
        String usbSpeed=prefs.getString("usbSpeed","");
        if (!usbSpeed.isEmpty()) out.append("\nСкорость USB · ").append(usbSpeed);
        out.append("\nРезервная запись в ГУ · ").append(UsbRecording.fallback(app)?"включена":"выключена");
        if (((RecorderApp)app).accessProbe())
            out.append("\nПапка USB через Android · ").append(UsbFolder.configured(app)?"доступ настроен":"не выбрана");
        out.append("\nРолик в ГУ · ").append(prefs.getInt("segmentMinutes",5)).append(" мин")
            .append("\nЛимит архива в ГУ · ").append(ClipStore.localLimitGiB(app)).append(" ГиБ")
            .append("\nХранение на USB · ").append(prefs.getInt("days",VideoArchive.DEFAULT_DAYS)).append(" дн.")
            .append("\nМассовый перенос · ").append(prefs.getString("lastBatch","ещё не запускался"))
            .append("\nПеренос · ").append(prefs.getString("lastArchive","ещё не запускался"))
            .append(UiLanguage.english()?"\nCopy incidents to USB · ":"\nКопировать происшествия на USB · ")
            .append(prefs.getBoolean(ArchiveService.BACKUP_KEY,true)?(UiLanguage.english()?"on":"вкл."):(UiLanguage.english()?"off":"выкл."))
            .append("\n").append(prefs.getString("lastIncidentBackup",UiLanguage.english()?"No incident backups yet":"Копирования происшествий ещё не было"))
            .append("\nПоследнее событие · ").append(prefs.getString("lastIncident","нет"));

        peripherals(app,out);
        int fps=prefs.getInt("fps",20);
        out.append("\n\nВИДЕОКОДЕРЫ\nПредпочтение · ").append(prefs.getBoolean("hevc",false)?"H.265":"H.264")
            .append(" · до ").append(fps).append(" кадр/с · ").append(prefs.getInt("mbps",4)).append(" Мбит/с");
        String lastEncoder=prefs.getString("lastEncoder","");
        if (!lastEncoder.isEmpty()) out.append("\nПоследний запущенный формат · ").append(lastEncoder);
        String encoded=prefs.getString("encodedVideo","");
        if (!encoded.isEmpty()) out.append("\nЗаписанный видеопоток · ").append(encoded);
        String timingUsb=prefs.getString("timingUsb",""),timingHu=prefs.getString("timingHu","");
        if (!timingUsb.isEmpty()) out.append("\nПоследний ролик USB · ").append(timingUsb);
        if (!timingHu.isEmpty()) out.append("\nПоследний ролик ГУ · ").append(timingHu);
        String rejected=prefs.getString("codecRejected","");
        if (!rejected.isEmpty()) out.append("\nОтклонённые настройки кодера").append(rejected);
        try {
            List<VideoEncoderOptions.Encoder> encoders=VideoEncoderOptions.discover();
            for (String name:new String[]{"H.264","H.265"}) {
                if (encoders.stream().noneMatch(encoder -> name.equals(VideoEncoderOptions.label(encoder.mime))))
                    out.append("\n").append(name).append(" · кодер отсутствует");
            }
            for (VideoEncoderOptions.Encoder encoder:encoders) {
                try { out.append("\n").append(encoder.capabilities()); }
                catch (RuntimeException e) { out.append("\n").append(encoder.name).append(" · ").append(error(e)); }
            }
        } catch (RuntimeException e) { out.append("\nMediaCodec — ").append(error(e)); }

        out.append("\n\nГОЛОВНОЕ УСТРОЙСТВО\n").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
            .append(" · ").append(Build.DEVICE)
            .append("\nAndroid ").append(Build.VERSION.RELEASE).append(" · API ").append(Build.VERSION.SDK_INT)
            .append("\nСборка — ").append(Build.DISPLAY).append(" · ").append(Build.VERSION.INCREMENTAL)
            .append("\nПлатформа — ").append(Build.HARDWARE).append(" · ").append(String.join(", ",Build.SUPPORTED_ABIS));
        ActivityManager am=app.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mem);
        out.append("\nОЗУ — доступно ").append(space(mem.availMem)).append(" из ").append(space(mem.totalMem))
            .append("\nOpenGL ES — ").append(am.getDeviceConfigurationInfo().getGlEsVersion());
    }

    private static String space(long bytes) {
        return String.format(Locale.ROOT,"%.1f ГиБ",bytes/1073741824.0);
    }

    // Enumerate only. No coordinates, sensor samples, audio, or USB serial numbers.
    private static void peripherals(Context app,StringBuilder out) {
        out.append("\n\nОБОРУДОВАНИЕ ANDROID");
        PackageManager pm=app.getPackageManager();
        out.append("\nGPS — ").append(feature(pm,PackageManager.FEATURE_LOCATION_GPS))
           .append("\nМикрофон — ").append(feature(pm,PackageManager.FEATURE_MICROPHONE))
           .append("\nUSB Host — ").append(feature(pm,PackageManager.FEATURE_USB_HOST));
        try {
            UsbManager usb=app.getSystemService(UsbManager.class);
            if (usb!=null) out.append("\nВидимых USB-устройств — ").append(usb.getDeviceList().size());
        } catch (RuntimeException e) { out.append("\nСписок USB недоступен — ").append(error(e)); }
        try {
            SensorManager sensors=app.getSystemService(SensorManager.class);
            int[] types={Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_MAGNETIC_FIELD};
            String[] names={"Акселерометр","Гироскоп","Магнитометр"};
            for (int i=0;i<types.length;i++) {
                Sensor sensor=sensors==null ? null : sensors.getDefaultSensor(types[i]);
                out.append("\n").append(names[i]).append(" — ")
                    .append(sensor==null ? "не виден приложению" : sensor.getName());
            }
        } catch (RuntimeException e) { out.append("\nДатчики недоступны — ").append(error(e)); }
    }

    private static String feature(PackageManager pm,String name) {
        try { return pm.hasSystemFeature(name) ? "заявлено системой" : "не заявлено системой"; }
        catch (RuntimeException e) { return error(e); }
    }

    static String error(Throwable e) {
        return e.getClass().getSimpleName()+(e.getMessage()==null?"":" · "+e.getMessage());
    }
}
