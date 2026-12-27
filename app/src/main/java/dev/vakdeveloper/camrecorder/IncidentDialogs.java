package dev.vakdeveloper.camrecorder;

import android.app.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class IncidentDialogs {
    private static String tr(String ru,String en) { return UiLanguage.english()?en:ru; }
    private static String title() { return tr("Происшествия","Incidents"); }
    private static String close() { return tr("Закрыть","Close"); }
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.uuuu",Locale.ROOT);
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("dd.MM.uuuu  HH:mm:ss",Locale.ROOT);
    private static String size(long bytes) {
        return String.format(Locale.ROOT,bytes<(1L<<30)?tr("%.1f МиБ","%.1f MiB"):tr("%.2f ГиБ","%.2f GiB"),
                bytes/(bytes<(1L<<30)?1048576.0:1073741824.0));
    }
    private static boolean alive(Activity a){ return !a.isDestroyed() && !a.isFinishing(); }
    private static void error(Activity a,String message) {
        if(alive(a)) new RecorderDialogBuilder(a).setTitle(title()).setMessage(message)
            .setPositiveButton(tr("Обновить","Refresh"),(d,i)->open(a)).setNegativeButton(close(),null).show();
    }

    private static Map<File,String> roots(Activity a) {
        Map<File,String> roots=new LinkedHashMap<>();
        for(RecorderStorage.Drive drive:RecorderStorage.drives(a))
            for(File path:drive.paths)
                if("Records".equals(path.getName()) && drive.volumeId!=null)
                    roots.put(path,drive.volumeId);
        return roots;
    }

    private static final String LOCAL=":internal:";
    private static boolean local(IncidentArchive day){ return LOCAL.equals(day.volume); }
    private static String location(IncidentArchive day){ return local(day)?tr("ГУ","HU"):"USB"; }
    private static File localRoot(Activity a){ return VideoArchive.incidents(new ClipStore(a).internal()); }
    private static boolean available(Activity a,IncidentArchive day) {
        return local(day)?localRoot(a).equals(day.records):day.volume.equals(roots(a).get(day.records));
    }

    static void open(Activity a) {
        new Thread(()->{
            try {
                Map<File,String> roots=roots(a);
                List<IncidentArchive> days=new ArrayList<>();
                File hu=localRoot(a);
                if(hu.exists()) days.addAll(IncidentArchive.scan(hu,LOCAL));
                boolean failed=false;
                for(Map.Entry<File,String> root:roots.entrySet()) {
                    try { days.addAll(IncidentArchive.scan(root.getKey(),root.getValue())); }
                    catch(IOException | RuntimeException e){ failed=true; }
                }
                final boolean unreadable=failed;
                days.sort(Comparator.comparing((IncidentArchive day)->day.date).reversed());
                boolean mounted=!roots.isEmpty() || RecorderStorage.hasMountedUsb(a);
                a.runOnUiThread(()->{
                    if(!alive(a)) return;
                    if(unreadable) Toast.makeText(a,tr("Не удалось прочитать USB","Cannot read USB"),Toast.LENGTH_LONG).show();
                    List<IncidentArchive> localDays=new ArrayList<>(),usbDays=new ArrayList<>();
                    String[] labels=new String[days.size()];
                    for(int i=0;i<labels.length;i++) {
                        IncidentArchive day=days.get(i);
                        (local(day)?localDays:usbDays).add(day);
                        labels[i]=location(day)+"  ·  "+DATE.format(day.date)+tr("  ·  файлов ","  ·  files ")+day.clips.size()+"  ·  "+size(day.bytes)
                                +(!local(day) && roots.size()>1?"  ·  "+day.volume:"");
                    }
                    AlertDialog.Builder b=new RecorderDialogBuilder(a).setTitle(title()).setNegativeButton(close(),null);
                    if(days.isEmpty()) b.setMessage(!mounted?tr("В ГУ нет происшествий. USB не подключён.","No incidents on the head unit. USB disconnected."):
                            tr("Нет сохранённых происшествий.","No saved incidents."));
                    else b.setItems(labels,(d,i)->details(a,days.get(i)));
                    if(!localDays.isEmpty()) b.setNeutralButton(tr("Удалить с ГУ","Delete from HU"),(d,i)->confirm(a,localDays,true));
                    if(!usbDays.isEmpty()) b.setPositiveButton(tr("Удалить с USB","Delete from USB"),(d,i)->confirm(a,usbDays,true));
                    b.show();
                });
            } catch(IOException | RuntimeException e) {
                a.runOnUiThread(()->error(a,tr("Не удалось прочитать архив USB","Cannot read USB archive")));
            }
        },"List USB incidents").start();
    }

    private static void details(Activity a,IncidentArchive day) {
        String[] labels=new String[day.clips.size()];
        for(int i=0;i<labels.length;i++) {
            IncidentArchive.Clip clip=day.clips.get(i);
            String name=clip.file.getName();
            labels[i]=TIME.format(VideoArchive.started(name))+
                    (ClipNames.index(name)>1?"  №"+ClipNames.index(name):"")+"  ·  "+size(clip.size);
        }
        new RecorderDialogBuilder(a).setTitle(location(day)+"  ·  "+DATE.format(day.date))
            .setItems(labels,(d,i)->play(a,day,day.clips.get(i)))
            .setNegativeButton(tr("Назад","Back"),(d,i)->open(a))
            .setPositiveButton(tr("Удалить за дату","Delete this date"),(d,i)->confirm(a,Collections.singletonList(day),false))
            .show();
    }

    private static void play(Activity a,IncidentArchive day,IncidentArchive.Clip clip) {
        new Thread(()->{
            boolean ok=available(a,day) && day.valid(clip);
            a.runOnUiThread(()->{
                if(!alive(a)) return;
                if(!ok){ error(a,tr("Ролик недоступен","Clip unavailable")); return; }
                VideoView video=new VideoView(a);
                FrameLayout frame=new FrameLayout(a);
                frame.setBackgroundColor(Color.BLACK);
                frame.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
                Dialog dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
                Button exit=new Button(a);
                RecorderStyle.action(exit);
                exit.setText(close());
                exit.setOnClickListener(v->dialog.dismiss());
                frame.addView(exit,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END));
                dialog.setContentView(frame);
                MediaController controls=new MediaController(a);
                video.setMediaController(controls);
                dialog.setOnDismissListener(d->{
                    controls.hide();
                    video.stopPlayback();
                    if(alive(a)) details(a,day);
                });
                video.setOnErrorListener((v,what,extra)->{
                    Toast.makeText(a,tr("Не удалось открыть ролик","Cannot play clip"),Toast.LENGTH_LONG).show();
                    dialog.dismiss();
                    return true;
                });
                dialog.show();
                video.setVideoPath(clip.file.getAbsolutePath());
                video.start();
            });
        },"Check incident clip").start();
    }

    private static void confirm(Activity a,List<IncidentArchive> days,boolean all) {
        int total=0;
        long bytes=0;
        for(IncidentArchive day:days) { total+=day.clips.size(); bytes+=day.bytes; }
        String scope=all?tr("Все происшествия","All incidents"):DATE.format(days.get(0).date);
        String reminder=a.getSharedPreferences("recorder",Activity.MODE_PRIVATE).getBoolean(ArchiveService.BACKUP_KEY,true)?tr("\nЕсли копии остались в ГУ, при следующем подключении они снова появятся на USB.",
                "\nCopies still on the head unit will be backed up again on reconnection."):"";
        new RecorderDialogBuilder(a).setTitle(location(days.get(0))+"  ·  "+scope+"  ·  "+size(bytes))
            .setMessage(local(days.get(0))?
                tr("Безвозвратно удалить копии происшествий из ГУ ("+total+")? Обычные записи и USB останутся без изменений.",
                   "Permanently delete incident copies from the head unit ("+total+")? Regular clips and USB are unaffected."):
                tr("Безвозвратно удалить копии происшествий с USB ("+total+")? Обычные записи и ГУ останутся без изменений.",
                   "Permanently delete incident copies from USB ("+total+")? Regular clips and the head unit are unaffected.")+reminder)
            .setNegativeButton(tr("Отмена","Cancel"),(d,i)->open(a))
            .setPositiveButton(tr("Удалить","Delete"),(d,i)->remove(a,days)).show();
    }

    private static void remove(Activity a,List<IncidentArchive> days) {
        Toast.makeText(a,tr("Удаление копий…","Deleting copies…"),Toast.LENGTH_SHORT).show();
        ArchiveService.incidentTask(()->{
            try {
                for(IncidentArchive day:days) {
                    if(!available(a,day)) throw new IOException("USB");
                    for(IncidentArchive.Clip clip:day.clips) if(!day.valid(clip)) throw new IOException("USB");
                }
                int count=0;
                for(IncidentArchive day:days) count+=day.deleteCopies();
                String result=tr("Удалено копий · ","Copies deleted · ")+count;
                a.runOnUiThread(()->{
                    if(alive(a)) {
                        Toast.makeText(a,result,Toast.LENGTH_SHORT).show();
                        open(a);
                    }
                });
            } catch(IOException | RuntimeException e) {
                a.runOnUiThread(()->error(a,tr("Не все копии удалены. Обновите список.",
                        "Some copies were not deleted. Refresh the list.")));
            }
        });
    }
}
