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
    private static final int EXPORT=407;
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
    static void settings(MainActivity a) {
        LinearLayout box=new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        int padding=(int)(20*a.getResources().getDisplayMetrics().density);
        box.setPadding(padding,0,padding,0); ScrollView scroll=new ScrollView(a); scroll.addView(box);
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
        Button channel=new Button(a); RecorderStyle.action(channel);
        String[] choices=en?new String[]{"Stable","Beta"}:new String[]{"Стабильный","Тестовый"};
        String title=en?"Update channel":"Канал обновлений";
        Runnable refreshChannel=()->{
            boolean beta=prefs(a).getBoolean("beta",false);
            channel.setText(title+" · "+choices[beta?1:0]);
            updates.setText(beta?(en?"Check on each launch":"Проверять обновления при каждом запуске"):
                (en?"Check for updates daily":"Проверять обновления раз в сутки"));
        };
        refreshChannel.run();
        channel.setOnClickListener(v -> new RecorderDialogBuilder(a).setTitle(title)
            .setSingleChoiceItems(choices,prefs(a).getBoolean("beta",false)?1:0,(dialog,index)->{
                prefs(a).edit().putBoolean("beta",index==1).apply();
                refreshChannel.run();
                dialog.dismiss();
                AppUpdates.check(a,true);
            }).show());
        box.addView(channel);
        Button checkNow=new Button(a); RecorderStyle.action(checkNow);
        checkNow.setText((UiLanguage.english()?"Check for updates":"Проверить обновления")+" · "+AppUpdates.version(a));
        checkNow.setOnClickListener(v -> AppUpdates.check(a,true));
        box.addView(checkNow);
        Button versions=new Button(a); RecorderStyle.action(versions);
        versions.setText(en?"Choose a test release":"Выбрать тестовый релиз");
        versions.setOnClickListener(v -> AppUpdates.catalog(a,refreshChannel));
        box.addView(versions);

        boolean captureActive=a.captureActive();
        CheckBox auto=check(a,box,"Автозапись по зажиганию · GWM Adapter","gwmAuto",false);
        if (!BootReceiver.supported(a)) auto.setVisibility(View.GONE);
        else {
            TextView help=new TextView(a);
            help.setText(show("Камеры H9 · запуск при включении зажигания, включая P. При выключении ролик сохраняется. Ожидание возобновляется после загрузки ГУ."));
            RecorderStyle.text(help,RecorderStyle.BODY);
            box.addView(help);
        }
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
        CheckBox boot=check(a,box,"Запуск штатных камер H9 после загрузки ГУ","boot",false);
        if (!H9Camera.supported() || android.os.Build.VERSION.SDK_INT>29) boot.setVisibility(View.GONE);
        auto.setOnCheckedChangeListener((v,on) -> {
            if (on) boot.setChecked(false);
            boot.setEnabled(!on);
        });
        auto.setEnabled(!captureActive);
        boot.setEnabled(!auto.isChecked() && !captureActive);
        Spinner mbps=number(a,box,"Битрейт, Мбит/с","mbps",4,2,4,8);
        Spinner fps=number(a,box,"Частота, до кадров/с","fps",20,15,20,25);
        Spinner scale=number(a,box,"Масштаб записи, %","videoScale",100,100,75,50);
        TextView info=new TextView(a); info.setText(show("При отключении USB кадры остаются в оперативной памяти до 10 с. Затем запись приостанавливается до подключения флешки. Если включён резерв, запись продолжится в ГУ. «Остановить» отменяет ожидание.\n«Происшествие» копирует вчерашние и сегодняшние ролики до нажатия. Без флешки доступные ролики сохраняются в ГУ. Копии удаляются только в разделе «Происшествия»."));
        if (captureActive) info.append(show("\nДлина ролика и параметры видео применятся при следующем запуске записи. Режим запуска можно изменить после остановки."));
        RecorderStyle.text(info,RecorderStyle.BODY);
        info.setPadding(0,padding/2,0,0); box.addView(info);
        if (((RecorderApp)a.getApplication()).accessProbe()) {
            Button usb=new Button(a); RecorderStyle.action(usb);
            usb.setText(show(UsbFolder.configured(a)?"Сменить папку USB":"Настроить USB"));
            usb.setOnClickListener(view -> a.chooseUsb(null));
            box.addView(usb);
        }
        new RecorderDialogBuilder(a).setTitle(show("Настройки записи")).setView(scroll).setNegativeButton(show("Отмена"),null)
            .setPositiveButton(show("Применить"),(d,i) -> {
                SharedPreferences.Editor edit=prefs(a).edit().putBoolean("checkUpdates",updates.isChecked())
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
                boolean canChangeMode=!captureActive && !a.captureActive();
                if (canChangeMode) edit.putBoolean("boot",boot.isChecked()).putBoolean("gwmAuto",auto.isChecked());
                boolean wasEnabled=prefs(a).getBoolean("checkUpdates",true);
                boolean backupChanged=backup.isChecked()!=prefs(a).getBoolean(ArchiveService.BACKUP_KEY,true);
                edit.apply();
                if(backupChanged) ArchiveService.invalidateBackup();
                a.applyWarp();
                if (speedWasEnabled!=speed.isChecked()) a.applySpeed();
                if (gpsWasEnabled!=gps.isChecked()) a.applyGps(true);
                if (wasEnabled!=updates.isChecked()) AppUpdates.auto(a);
                if (canChangeMode && auto.isChecked()) a.enableAuto();
                ArchiveService.kick(a);
                a.changeLanguage(language.getSelectedItemPosition()==1);
            }).show();
    }
    private static final class SavedClip {
        final String name, source;
        final long size;

        SavedClip(String name,String source,long size) {
            this.name=name;
            this.source=source;
            this.size=size;
        }
        boolean protectedClip() { return name.endsWith("-save.mp4"); }
        boolean sample(ClipStore store) { return store.samples().equals(new File(source).getParentFile()); }
        boolean local(ClipStore store) {
            return sample(store) || store.internal().equals(new File(source).getParentFile());
        }
    }

    static void archive(Activity a) {
        new Thread(() -> {
            Map<String,SavedClip> all=new HashMap<>();
            ClipStore store=new ClipStore(a);
            List<File> local=new ArrayList<>();
            for (File file : store.completed()) {
                if(store.internal().equals(file.getParentFile()) || store.samples().equals(file.getParentFile()))
                    local.add(file);
                all.putIfAbsent(file.getAbsolutePath(), new SavedClip(file.getName(),file.getAbsolutePath(),file.length()));
            }
            try {
                UsbFolder usb=UsbFolder.destination(a);
                if (usb!=null) {
                    for (ArchiveDirectory.Entry file : VideoArchive.archivedClips(usb))
                        all.putIfAbsent(file.name(),new SavedClip(file.name(),file.contentUri(),file.size()));
                }
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("CamRecorder","Список роликов USB",e);
            }
            List<SavedClip> files=new ArrayList<>(all.values());
            files.sort(Comparator.comparing(SavedClip::protectedClip).reversed()
                .thenComparing(clip -> clip.name,ClipNames.ORDER.reversed()));
            java.time.format.DateTimeFormatter date=java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy  HH:mm:ss");
            String[] labels=new String[files.size()];
            for (int i=0;i<labels.length;i++) {
                SavedClip clip=files.get(i);
                String location=clip.sample(store)?"ГУ · пробный":clip.local(store)?"ГУ":"USB";
                labels[i]=show(location)+"  ·  "+show(clip.protectedClip()?"Защищён  ·  ":"")+date.format(VideoArchive.started(clip.name))+
                    (ClipNames.index(clip.name)>1?"  №"+ClipNames.index(clip.name):"")+"  ·  "+
                    String.format(Locale.ROOT,show("%.1f МБ"),clip.size/1048576.0);
            }
            a.runOnUiThread(() -> {
                if (a.isDestroyed() || a.isFinishing()) return;
                boolean en=UiLanguage.english();
                int dp=Math.round(a.getResources().getDisplayMetrics().density*8);
                LinearLayout panel=new LinearLayout(a);
                panel.setOrientation(LinearLayout.VERTICAL);
                ListView list=new ListView(a);
                list.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_list_item_1,labels));
                if(files.isEmpty()){
                    TextView empty=new TextView(a);
                    RecorderStyle.text(empty,RecorderStyle.BODY);
                    empty.setPadding(3*dp,2*dp,3*dp,2*dp);
                    empty.setText(show("Завершённых роликов пока нет."));
                    panel.addView(empty);
                } else {
                    int height=Math.min(a.getResources().getDisplayMetrics().heightPixels/2,
                            Math.min(10,files.size())*7*dp);
                    panel.addView(list,new LinearLayout.LayoutParams(-1,height));
                }
                LinearLayout row=new LinearLayout(a);
                row.setPadding(dp,dp,dp,dp);
                panel.addView(row);
                AlertDialog dialog=new RecorderDialogBuilder(a).setTitle(show("Архив")).setView(panel).create();
                HorizontalScrollView actions=new HorizontalScrollView(a);
                LinearLayout left=new LinearLayout(a);
                actions.addView(left);
                row.addView(actions,new LinearLayout.LayoutParams(0,-2,1));
                archiveAction(left,en?"HU → USB":"ГУ → USB",dp,()->{dialog.dismiss();moveAll(a,false,null);});
                archiveAction(left,en?"USB → HU":"USB → ГУ",dp,()->{dialog.dismiss();confirmImport(a,null);});
                archiveAction(left,en?"Clear HU":"Очистить ГУ",dp,()->confirmClear(a,dialog,store,local))
                        .setEnabled(!local.isEmpty());
                archiveAction(left,en?"Incidents":"Происшествия",dp,()->{dialog.dismiss();IncidentDialogs.open(a);});
                archiveAction(row,show("Закрыть"),dp,dialog::dismiss);
                list.setOnItemClickListener((parent,view,i,id)->{
                    dialog.dismiss();
                    SavedClip clip=files.get(i);
                    if (!clip.local(store)) {
                        new RecorderDialogBuilder(a).setTitle(labels[i])
                            .setPositiveButton("USB → ГУ",(x,k)->confirmImport(a,clip.name))
                            .setNeutralButton(show("Сохранить как…"),(x,k)->selectExport(a,clip))
                            .setNegativeButton(show("Отмена"),null).show();
                        return;
                    }
                    new RecorderDialogBuilder(a).setTitle(labels[i])
                        .setMessage(show("Оригинал в ГУ будет удалён после проверки копии на USB.")+"\n"+clip.name)
                        .setPositiveButton(en?"HU → USB":"ГУ → USB",(dialog1,which) -> {
                            try { ArchiveService.transfer(a,clip.name,clip.sample(store)); }
                            catch (RuntimeException e) {
                                Toast.makeText(a,show("Ошибка переноса · "+HardwareDiagnostics.error(e)),Toast.LENGTH_LONG).show();
                            }
                        })
                        .setNeutralButton(show("Сохранить как…"),(dialog1,which) -> selectExport(a,clip))
                        .setNegativeButton(show("Отмена"),null).show();
                });
                dialog.show();
            });
        },"List clips").start();
    }
    private static Button archiveAction(LinearLayout row,String title,int gap,Runnable action){
        Button b=new Button(row.getContext(),null,android.R.attr.buttonBarButtonStyle);
        RecorderStyle.action(b);
        b.setText(title);
        b.setSingleLine();
        b.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
        lp.setMargins(gap,0,gap,0);
        row.addView(b,lp);
        return b;
    }

    private static void confirmClear(Activity a,AlertDialog archive,ClipStore store,List<File> local){
        boolean en=UiLanguage.english();
        String message=en?"Permanently delete "+local.size()+" saved clips from the head unit, including test clips? Incident copies, USB and active recordings are unaffected.":
            "Удалить без возможности восстановления все сохранённые ролики на ГУ ("+local.size()+"), включая пробные?\n\nКопии происшествий в ГУ, записи на USB и текущая запись останутся.";
        new RecorderDialogBuilder(a).setTitle(en?"Clear head unit":"Очистить ГУ")
            .setMessage(message).setNegativeButton(show("Отмена"),null)
            .setPositiveButton(en?"Delete all":"Удалить всё",(d,i)->{
                if(ArchiveService.busy()){
                    Toast.makeText(a,en?"Wait for transfer to finish":"Дождитесь завершения переноса",Toast.LENGTH_LONG).show();
                    return;
                }
                archive.dismiss();
                new Thread(()->{
                    if(VideoArchive.hasIncident(store.internal())) {
                        a.runOnUiThread(()->Toast.makeText(a,en?"Wait for the incident to be saved":"Дождитесь сохранения происшествия",Toast.LENGTH_LONG).show());
                        return;
                    }
                    int count=VideoArchive.clearLocal(store.internal(),store.samples(),local);
                    ArchiveService.kick(a);
                    a.runOnUiThread(()->{
                        if(a.isFinishing() || a.isDestroyed()) return;
                        Toast.makeText(a,(en?"Deleted ":"Удалено с ГУ · ")+count+(en?" of ":" из ")+local.size(),Toast.LENGTH_LONG).show();
                        archive(a);
                    });
                },"Clear local clips").start();
            }).show();
    }

    private static void confirmImport(Activity a,String only) {
        boolean en=UiLanguage.english();
        String question=en
                ? (only==null?"Move all completed clips":"Move this clip")+" to test recordings on the head unit?"
                : (only==null?"Переместить все завершённые ролики":"Переместить этот ролик")+" в пробные записи ГУ?";
        String warning=en
                ? "Originals will be deleted from USB after SHA-256 verification.\nAt least 512 MiB will remain free on the head unit."
                : "После проверки SHA-256 оригиналы будут удалены с USB.\nНа ГУ останется не менее 512 МиБ свободного места.";
        new RecorderDialogBuilder(a).setTitle(en?"USB → HU":"USB → ГУ")
            .setMessage(question+(only==null?"":"\n"+only)+"\n\n"+warning)
            .setNegativeButton(show("Отмена"),null)
            .setPositiveButton(en?"Move":"Переместить",(d,i)->moveAll(a,true,only)).show();
    }
    private static void moveAll(Activity a,boolean reverse,String only) {
        ManualTransfer job;
        try { job=ArchiveService.transferAll(a,reverse,only); }
        catch (RuntimeException e) {
            Toast.makeText(a,show("Ошибка переноса · "+HardwareDiagnostics.error(e)),Toast.LENGTH_LONG).show();
            return;
        }
        boolean en=UiLanguage.english();
        LinearLayout box=new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(24*a.getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad,pad,pad);
        TextView text=new TextView(a);
        RecorderStyle.text(text,RecorderStyle.BODY);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(text);
        box.addView(bar);
        AlertDialog dialog=new RecorderDialogBuilder(a).setTitle(job.reverse?"USB → ГУ":"ГУ → USB").setView(box)
                .setNeutralButton("Остановить",(d,i)->job.cancelled=true)
                .setPositiveButton(en?"Hide":"Скрыть",null).show();
        new Runnable(){
            public void run(){
                if (!dialog.isShowing() || a.isFinishing() || a.isDestroyed()) return;
                String result=job.result;
                bar.setIndeterminate(job.total==0 && result==null);
                bar.setProgress(job.percent);
                text.setText(result==null?job.details():result);
                if(result==null) bar.postDelayed(this,250);
                else {
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.GONE);
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(show("Закрыть"));
                }
            }
        }.run();
    }

    private static void selectExport(Activity a,SavedClip clip) {
        Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("video/mp4").putExtra(Intent.EXTRA_TITLE,clip.name);
        try {
            prefs(a).edit().putString("export",clip.source).apply();
            a.startActivityForResult(create,EXPORT);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a,show("На ГУ отсутствует системный выбор файла"),Toast.LENGTH_LONG).show();
        }
    }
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
