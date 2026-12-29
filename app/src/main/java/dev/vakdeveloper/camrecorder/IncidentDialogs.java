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

    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.uuuu",Locale.ROOT);
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("dd.MM.uuuu  HH:mm:ss",Locale.ROOT);
    static String label(IncidentArchive event) {
        return (event.legacy?DATE:TIME).format(event.at);
    }
    static String size(long bytes) {
        return String.format(Locale.ROOT,bytes<(1L<<30)?tr("%.1f МиБ","%.1f MiB"):tr("%.2f ГиБ","%.2f GiB"),
                bytes/(bytes<(1L<<30)?1048576.0:1073741824.0));
    }
    private static boolean alive(Activity a){ return !a.isDestroyed() && !a.isFinishing(); }
    private static Map<File,String> roots(Activity a) {
        Map<File,String> roots=new LinkedHashMap<>();
        for(RecorderStorage.Drive drive:RecorderStorage.drives(a))
            for(File path:drive.paths)
                if("Records".equals(path.getName()) && drive.volumeId!=null)
                    roots.put(path,drive.volumeId);
        return roots;
    }

    private static final String LOCAL=":internal:";
    static boolean local(IncidentArchive day){ return LOCAL.equals(day.volume); }
    static String location(IncidentArchive day){ return local(day)?tr("ГУ","HU"):"USB"; }
    private static File localRoot(Activity a){ return VideoArchive.incidents(new ClipStore(a).internal()); }
    private static boolean available(Activity a,IncidentArchive day) {
        return local(day)?localRoot(a).equals(day.records):day.volume.equals(roots(a).get(day.records));
    }

    static AlertDialog period(Activity a,IncidentRequest event,boolean recording) {
        int dp=Math.round(16*a.getResources().getDisplayMetrics().density);
        ScrollView scroll=new ScrollView(a);
        LinearLayout panel=new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp,dp/2,dp,dp/2);
        scroll.addView(panel);
        TextView header=new TextView(a);
        RecorderStyle.text(header,RecorderStyle.BODY);
        header.setText((recording?tr("Сначала сохранится текущий ролик. Запись продолжается.\n",
                "The current clip is saved first. Recording continues.\n"):"")+
                tr("Сохранить записи за последние","Save recordings from the last"));
        panel.addView(header);
        TextView range=new TextView(a);
        RecorderStyle.text(range,RecorderStyle.BODY);
        int[] selected={IncidentRequest.DEFAULT};
        String save=tr("Сохранить","Save");
        AlertDialog dialog=new RecorderDialogBuilder(a).automatic().setTitle(tr("Происшествие","Incident"))
                .setView(scroll).setPositiveButton(save,null).create();
        android.os.CountDownTimer timer=new android.os.CountDownTimer(10000,250) {
            public void onTick(long left) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(save+" ("+((left+999)/1000)+")");
            }
            public void onFinish() { dialog.dismiss(); }
        };
        RadioButton[] options=new RadioButton[IncidentRequest.PERIODS.length];
        String[] labels=UiLanguage.english()
                ?new String[]{"15 min","30 min","1 h","2 h","3 h","6 h","12 h","24 h"}
                :new String[]{"15 мин","30 мин","1 час","2 часа","3 часа","6 часов","12 ч","24 ч"};
        Runnable render=()->{
            for(int i=0;i<options.length;i++) options[i].setChecked(IncidentRequest.PERIODS[i]==selected[0]);
            range.setText(TIME.format(event.at.minusMinutes(selected[0]))+"  —  "+TIME.format(event.at));
        };
        LinearLayout row=null;
        int columns=a.getResources().getConfiguration().screenWidthDp>=850?4:2;
        for(int i=0;i<options.length;i++) {
            if(i%columns==0) { row=new LinearLayout(a); panel.addView(row); }
            RadioButton b=options[i]=new RadioButton(a);
            RecorderStyle.text(b,RecorderStyle.BODY);
            b.setMinHeight(dp*3);
            b.setText(labels[i]);
            int minutes=IncidentRequest.PERIODS[i];
            b.setOnClickListener(v->{
                timer.cancel();
                selected[0]=minutes;
                render.run();
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(save);
            });
            row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        }
        panel.addView(range);
        render.run();
        android.content.Context app=a.getApplicationContext();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d->{
            timer.cancel();
            ArchiveService.incidentTask(()->{
                try { event.confirm(selected[0]); }
                catch(IOException e) { ArchiveService.incidentError(app,e.getMessage()); }
                ArchiveService.kick(app);
            });
        });
        dialog.show();
        timer.start();
        return dialog;
    }

    static final class Index {
        final List<IncidentArchive> days=new ArrayList<>();
        boolean failed;
        boolean mounted;

        Index(Activity a) {
            File hu=localRoot(a);
            if(hu.exists()) add(hu,LOCAL);
            try {
                Map<File,String> roots=roots(a);
                mounted=!roots.isEmpty() || RecorderStorage.hasMountedUsb(a);
                for(Map.Entry<File,String> root:roots.entrySet()) add(root.getKey(),root.getValue());
            } catch(RuntimeException e) { failed=true; }
            days.sort(Comparator.comparing((IncidentArchive day)->day.at).reversed());
        }
        private void add(File root,String volume) {
            try { days.addAll(IncidentArchive.scan(root,volume)); }
            catch(IOException | RuntimeException e) { failed=true; }
        }
        void warn(Activity a) {
            if(failed) Toast.makeText(a,tr("Не все происшествия удалось прочитать",
                    "Some incidents could not be read"),Toast.LENGTH_LONG).show();
        }
    }

    static void showCopies(Activity a,List<IncidentArchive> copies,AlertDialog archive) {
        if(copies.size()==1) { details(a,copies.get(0),archive); return; }
        String[] rows=new String[copies.size()];
        for(int i=0;i<rows.length;i++) {
            IncidentArchive day=copies.get(i);
            rows[i]=location(day)+(local(day)?"":"  ·  "+day.volume)+tr("  ·  файлов ","  ·  files ")+
                    day.clips.size()+"  ·  "+size(day.bytes);
        }
        new RecorderDialogBuilder(a).setTitle(label(copies.get(0)))
                .setItems(rows,(d,i)->details(a,copies.get(i),archive)).show();
    }

    private static void details(Activity a,IncidentArchive day,AlertDialog archive) {
        String[] labels=new String[day.clips.size()];
        for(int i=0;i<labels.length;i++) {
            IncidentArchive.Clip clip=day.clips.get(i);
            String name=clip.file.getName();
            labels[i]=TIME.format(VideoArchive.started(name))+
                    (ClipNames.index(name)>1?"  №"+ClipNames.index(name):"")+"  ·  "+size(clip.size);
        }
        new RecorderDialogBuilder(a).destructive().setTitle(location(day)+"  ·  "+label(day))
            .setItems(labels,(d,i)->play(a,day,day.clips.get(i),archive))
            .setNegativeButton(tr("Назад","Back"),null)
            .setPositiveButton(day.legacy?tr("Удалить за дату","Delete this date"):tr("Удалить событие","Delete event"),(d,i)->ArchiveDialog.deleteEvent(a,archive,day))
            .show();
    }

    private static void play(Activity a,IncidentArchive day,IncidentArchive.Clip clip,AlertDialog archive) {
        new Thread(()->{
            boolean ok=available(a,day) && day.valid(clip);
            a.runOnUiThread(()->{
                if(!alive(a)) return;
                if(!ok){ Toast.makeText(a,tr("Ролик недоступен","Clip unavailable"),Toast.LENGTH_LONG).show(); return; }
                player(a,android.net.Uri.fromFile(clip.file),()->details(a,day,archive));
            });
        },"Check incident clip").start();
    }

    static void player(Activity a,android.net.Uri uri,Runnable onBack) {
        VideoView video=new VideoView(a);
        FrameLayout frame=new FrameLayout(a);
        frame.setBackgroundColor(Color.BLACK);
        frame.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        Dialog dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        Button exit=RecorderStyle.close(a,v->dialog.dismiss());
        frame.addView(exit,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END));
        dialog.setContentView(frame);
        MediaController controls=new MediaController(a);
        video.setMediaController(controls);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d->{
            controls.hide();
            video.stopPlayback();
            if(alive(a) && onBack!=null) onBack.run();
        });
        video.setOnErrorListener((v,what,extra)->{
            Toast.makeText(a,tr("Не удалось открыть ролик","Cannot play clip"),Toast.LENGTH_LONG).show();
            dialog.dismiss();
            return true;
        });
        dialog.show();
        video.setVideoURI(uri);
        video.start();
    }

    static int deleteChecked(Activity a,List<IncidentArchive> days) throws IOException {
        for(IncidentArchive day:days) {
            if(!available(a,day)) throw new IOException("USB");
            for(IncidentArchive.Clip clip:day.clips) if(!day.valid(clip)) throw new IOException("USB");
        }
        int count=0;
        for(IncidentArchive day:days) count+=day.deleteCopies();
        return count;
    }

}
