package dev.vakdeveloper.camrecorder;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import static dev.vakdeveloper.camrecorder.UiLanguage.show;

final class RecorderDialogs {
    static final int EXPORT=407;
    private static SharedPreferences prefs(Activity a) { return a.getSharedPreferences("recorder",Context.MODE_PRIVATE); }
    private static CheckBox check(Activity a,LinearLayout parent,String name,String key,boolean initial) {
        CheckBox b=new CheckBox(a);
        b.setText(show(name));
        RecorderStyle.text(b,RecorderStyle.BODY);
        b.setMinHeight(Math.round(48*a.getResources().getDisplayMetrics().density));
        b.setChecked(prefs(a).getBoolean(key,initial));
        parent.addView(b); return b;
    }
    private static Spinner number(Activity a, LinearLayout parent, String title,String key,int initial,Integer... options) {
        LinearLayout row=new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t=new TextView(a); t.setText(show(title)); RecorderStyle.text(t,RecorderStyle.BODY);
        row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        Spinner spinner=new Spinner(a);
        ArrayAdapter<Integer> adapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); spinner.setAdapter(adapter);
        spinner.setSelection(Math.max(0,adapter.getPosition(prefs(a).getInt(key,initial))));
        row.setMinimumHeight(Math.round(48*a.getResources().getDisplayMetrics().density));
        row.addView(spinner); parent.addView(row); return spinner;
    }
    private static void addAction(LinearLayout parent,Button b) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=RecorderStyle.dp(parent.getContext(),8);
        parent.addView(b,lp);
    }
    static void settings(MainActivity a) {
        LinearLayout box=new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        int padding=(int)(20*a.getResources().getDisplayMetrics().density);
        box.setPadding(padding,0,padding,0); ScrollView scroll=new ScrollView(a); scroll.addView(box);
        scroll.setPadding(0,padding/2,0,padding/2);
        LinearLayout languageRow=new LinearLayout(a);
        languageRow.setMinimumHeight(Math.round(48*a.getResources().getDisplayMetrics().density));
        languageRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView languageLabel=new TextView(a);
        languageLabel.setText(UiLanguage.english()?"App language":"Язык приложения");
        RecorderStyle.text(languageLabel,RecorderStyle.BODY);
        languageRow.addView(languageLabel,new LinearLayout.LayoutParams(0,-2,1));
        Spinner language=new Spinner(a);
        ArrayAdapter<String> languages=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,
                new String[]{"Русский","English"});
        languages.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        language.setAdapter(languages);
        language.setSelection(UiLanguage.english()?1:0);
        languageRow.addView(language);
        box.addView(languageRow);
        CheckBox updates=check(a,box,UiLanguage.english()?"Check for updates daily":"Проверять обновления раз в сутки","checkUpdates",true);
        boolean en=UiLanguage.english();
        Button channel=RecorderStyle.button(a,RecorderStyle.PANEL);
        String[] choices=en?new String[]{"Stable","Beta"}:new String[]{"Стабильный","Тестовый"};
        String title=en?"Update channel":"Канал обновлений";
        boolean[] pendingBeta={prefs(a).getBoolean("beta",false)};
        Runnable refreshChannel=()->{
            boolean beta=pendingBeta[0];
            channel.setText(title+" · "+choices[beta?1:0]);
            updates.setText(beta?(en?"Check on launch, at ignition and hourly during trips":"Проверять при запуске, включении зажигания и каждый час в поездке"):
                (en?"Check for updates daily":"Проверять обновления раз в сутки"));
        };
        refreshChannel.run();
        channel.setOnClickListener(v -> new RecorderDialogBuilder(a).setTitle(title)
            .setSingleChoiceItems(choices,pendingBeta[0]?1:0,(dialog,index)->{
                pendingBeta[0]=index==1;
                refreshChannel.run();
                dialog.dismiss();
            }).show());
        addAction(box,channel);
        Button checkNow=RecorderStyle.button(a,RecorderStyle.PANEL);
        checkNow.setText((UiLanguage.english()?"Check for updates":"Проверить обновления")+" · "+AppUpdates.version(a));
        checkNow.setOnClickListener(v -> {
            if(pendingBeta[0]!=prefs(a).getBoolean("beta",false))
                Toast.makeText(a,en?"Apply the new channel first":"Сначала примените смену канала",Toast.LENGTH_SHORT).show();
            else AppUpdates.check(a,true);
        });
        addAction(box,checkNow);
        Button versions=RecorderStyle.button(a,RecorderStyle.PANEL);
        versions.setText(en?"Choose a test release":"Выбрать тестовый релиз");
        versions.setOnClickListener(v -> AppUpdates.catalog(a,()->{pendingBeta[0]=true;refreshChannel.run();}));
        addAction(box,versions);

        boolean captureActive=a.captureActive();
        Spinner days=number(a,box,"Хранить на USB, дней","days",VideoArchive.DEFAULT_DAYS,1,2,3,4,5,6,7,10,14,21,30,60,90);
        CheckBox reserveHu=check(a,box,"Писать в память ГУ без доступной флешки",UsbRecording.FALLBACK_KEY,false);
        CheckBox backup=check(a,box,en?"Copy incidents to USB":"Копировать происшествия на USB",ArchiveService.BACKUP_KEY,true);
        Spinner localLimit=number(a,box,"Архив в памяти ГУ, ГиБ",ClipStore.LOCAL_LIMIT_KEY,
                ClipStore.DEFAULT_LOCAL_GIB,1,2,4,8,16,32);
        Spinner minutes=number(a,box,"Длина ролика, мин","segmentMinutes",5,1,3,5);
        CheckBox directions=check(a,box,UiLanguage.english()?"Camera labels in video":"Подписи камер на видео","directions",true);
        CheckBox speed=check(a,box,"Скорость автомобиля на видео",GwmSpeed.KEY,true);
        boolean speedWasEnabled=speed.isChecked();
        if (((RecorderApp)a.getApplication()).accessProbe()) speed.setVisibility(View.GONE);
        CheckBox stamp=check(a,box,"Дата и время на видео","stamp",true);
        CheckBox gps=check(a,box,"Координаты GPS на видео",GpsOverlay.KEY,true);
        boolean gpsWasEnabled=gps.isChecked();
        if (((RecorderApp)a.getApplication()).accessProbe()) gps.setVisibility(View.GONE);
        CheckBox warp=check(a,box,"Коррекция «рыбьего глаза» для 4 камер","warp",false);
        CheckBox hevc=check(a,box,"H.265, если доступен","hevc",false);
        Spinner mbps=number(a,box,"Битрейт, Мбит/с","mbps",4,2,4,8);
        Spinner fps=number(a,box,"Частота, до кадров/с","fps",20,15,20,25);
        Spinner scale=number(a,box,"Масштаб записи, %","videoScale",100,100,75,50);
        TextView info=new TextView(a); info.setText(show("При отключении USB кадры остаются в оперативной памяти до 10 с. Затем запись приостанавливается до подключения флешки. Если включён резерв, запись продолжится в ГУ.\n«Происшествие» сохраняет текущий ролик первым. Выберите период до нажатия или подождите 10 секунд, чтобы сохранить последние 30 минут. Без флешки доступные ролики сохраняются в ГУ. Копии удаляются только в разделе «Происшествия»."));
        if (captureActive) info.append(show("\nДлина ролика и параметры видео применятся при следующем запуске записи."));
        RecorderStyle.text(info,RecorderStyle.BODY);
        info.setPadding(0,padding/2,0,0); box.addView(info);
        if (((RecorderApp)a.getApplication()).accessProbe()) {
            Button usb=RecorderStyle.button(a,RecorderStyle.PANEL);
            usb.setText(show(UsbFolder.configured(a)?"Сменить папку USB":"Настроить USB"));
            usb.setOnClickListener(view -> a.chooseUsb(null));
            addAction(box,usb);
        }
        new RecorderDialogBuilder(a).setTitle(show("Настройки записи")).setView(scroll).setNegativeButton(show("Отмена"),null)
            .setPositiveButton(show("Применить"),(d,i) -> {
                boolean changed=pendingBeta[0]!=prefs(a).getBoolean("beta",false);
                SharedPreferences.Editor edit=prefs(a).edit().putBoolean("beta",pendingBeta[0]).putBoolean("checkUpdates",updates.isChecked())
                    .putInt("days",(Integer)days.getSelectedItem()).putBoolean("stamp",stamp.isChecked())
                    .putBoolean(GwmSpeed.KEY,speed.isChecked())
                    .putBoolean(GpsOverlay.KEY,gps.isChecked())
                    .putBoolean("directions",directions.isChecked())
                    .putBoolean("hevc",hevc.isChecked()).putBoolean("warp",warp.isChecked())
                    .putBoolean(UsbRecording.FALLBACK_KEY,reserveHu.isChecked())
                    .putBoolean(ArchiveService.BACKUP_KEY,backup.isChecked())
                    .putInt(ClipStore.LOCAL_LIMIT_KEY,(Integer)localLimit.getSelectedItem())
                    .putInt("segmentMinutes",(Integer)minutes.getSelectedItem()).putInt("mbps",(Integer)mbps.getSelectedItem())
                    .putInt("fps",(Integer)fps.getSelectedItem()).putInt("videoScale",(Integer)scale.getSelectedItem());
                boolean wasEnabled=prefs(a).getBoolean("checkUpdates",true);
                boolean backupChanged=backup.isChecked()!=prefs(a).getBoolean(ArchiveService.BACKUP_KEY,true);
                edit.apply();
                if(backupChanged) ArchiveService.invalidateBackup();
                a.applyWarp();
                if (speedWasEnabled!=speed.isChecked()) a.applySpeed();
                if (gpsWasEnabled!=gps.isChecked()) a.applyGps(true);
                if (changed || wasEnabled!=updates.isChecked()) AppUpdates.auto(a);
                if(changed) AppUpdates.check(a,true);
                ArchiveService.kick(a);
                a.changeLanguage(language.getSelectedItemPosition()==1);
            }).show();
    }
    static void archive(Activity a) { ArchiveDialog.open(a); }

    static void exportResult(Activity a,int request,int result,Intent data) {
        if (request!=EXPORT) return;
        String path=prefs(a).getString("export",null); prefs(a).edit().remove("export").apply();
        if (result!=Activity.RESULT_OK || data==null || data.getData()==null || path==null) return;
        Uri uri=data.getData();
        Context app=a.getApplicationContext();
        new Thread(() -> {
            String message;
            if (uri.toString().equals(path)) return;
            try (InputStream in=path.startsWith("content://") ?
                        app.getContentResolver().openInputStream(Uri.parse(path)) : new FileInputStream(path);
                    OutputStream out=app.getContentResolver().openOutputStream(uri,"w")) {
                if (in==null || out==null) throw new IOException("Папка недоступна");
                byte[] bytes=new byte[256*1024]; int n;
                while ((n=in.read(bytes))!=-1) out.write(bytes,0,n);
                out.flush(); message="Копия сохранена";
            } catch (Exception e) { message="Ошибка экспорта: "+e.getMessage(); }
            final String text=show(message);
            a.runOnUiThread(() -> Toast.makeText(app,text,Toast.LENGTH_LONG).show());
        },"Export clip").start();
    }
}
