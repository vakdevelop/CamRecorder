package dev.vakdeveloper.camrecorder;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.Gravity;
import android.widget.*;
import java.util.Locale;

import static dev.vakdeveloper.camrecorder.RecorderStyle.*;

/** One player for archive clips and protected incident copies. */
final class ClipPlayer {
    private static final float[] RATES={1f,1.5f,2f,4f};
    private final Activity activity;
    private final Dialog dialog;
    private final VideoView video;
    private final SeekBar timeline;
    private final TextView elapsed,total;
    private final Button play,speed;
    private MediaPlayer player;
    private int rate;
    private boolean dragging,ended;

    static void show(Activity activity,Uri uri) {
        new ClipPlayer(activity,uri);
    }

    private static String tr(String ru,String en){return UiLanguage.english()?en:ru;}

    private ClipPlayer(Activity a,Uri uri) {
        activity=a;
        dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout root=new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        FrameLayout frame=new FrameLayout(a);
        video=new VideoView(a);
        frame.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        frame.addView(close(a,v->dialog.dismiss()),new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END));
        root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout bar=new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BG);
        int gap=dp(a,12);
        bar.setPadding(gap,gap,gap,gap);
        play=button(a,PRIMARY);
        play.setText(tr("Пауза","Pause"));
        play.setOnClickListener(v->toggle());
        bar.addView(play,new LinearLayout.LayoutParams(dp(a,192),-2));
        elapsed=clock();
        total=clock();
        bar.addView(elapsed);
        timeline=new SeekBar(a);
        timeline.setMinimumHeight(dp(a,52));
        timeline.setContentDescription(tr("Перемотка","Seek"));
        timeline.setProgressTintList(ColorStateList.valueOf(PRIMARY));
        timeline.setThumbTintList(ColorStateList.valueOf(PRIMARY));
        timeline.setProgressBackgroundTintList(ColorStateList.valueOf(SECONDARY));
        bar.addView(timeline,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(total);
        speed=button(a,PANEL);
        speed.setContentDescription(tr("Скорость воспроизведения","Playback speed"));
        speed.setOnClickListener(v->{
            rate=(rate+1)%RATES.length;
            // Setting PlaybackParams on a paused MediaPlayer resumes playback.
            if(video.isPlaying()) applyRate();
            showRate();
        });
        showRate();
        bar.addView(speed,new LinearLayout.LayoutParams(dp(a,96),-2));
        root.addView(bar);
        dialog.setContentView(root);
        play.setEnabled(false);
        speed.setEnabled(false);
        timeline.setEnabled(false);
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            public void onProgressChanged(SeekBar bar,int ms,boolean user){
                if(!user) return;
                elapsed.setText(time(ms));
                if(!dragging) seek(ms);
            }
            public void onStopTrackingTouch(SeekBar bar){
                dragging=false;
                seek(bar.getProgress());
            }
        });
        video.setOnPreparedListener(mp->{
            player=mp;
            int length=mp.getDuration();
            timeline.setEnabled(length>0);
            timeline.setMax(Math.max(0,length));
            total.setText(time(Math.max(0,length)));
            play.setEnabled(true);
            speed.setEnabled(true);
            video.start();
            applyRate();
            play.setText(tr("Пауза","Pause"));
            timeline.removeCallbacks(tick);
            timeline.post(tick);
        });
        video.setOnCompletionListener(mp->{
            ended=true;
            play.setText(tr("Повторить","Replay"));
            if(!dragging) position(timeline.getMax());
        });
        video.setOnErrorListener((mp,what,extra)->{
            Toast.makeText(a,tr("Не удалось открыть ролик","Cannot play clip"),Toast.LENGTH_LONG).show();
            dialog.dismiss();
            return true;
        });
        dialog.setOnDismissListener(d->{
            timeline.removeCallbacks(tick);
            player=null;
            video.stopPlayback();
        });
        dialog.show();
        video.setVideoURI(uri);
    }

    private TextView clock(){
        TextView label=new TextView(activity);
        text(label,BODY);
        label.setTextColor(TEXT);
        label.setGravity(Gravity.CENTER);
        label.setMinWidth(dp(activity,78));
        label.setText("00:00");
        return label;
    }

    private static String time(int ms){
        int s=ms/1000;
        return s>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60):
                String.format(Locale.ROOT,"%02d:%02d",s/60,s%60);
    }

    private void position(int ms){
        timeline.setProgress(ms);
        elapsed.setText(time(ms));
    }

    private final Runnable tick=new Runnable(){
        public void run(){
            if(!dialog.isShowing()) return;
            if(!dragging && video.isPlaying()) position(video.getCurrentPosition());
            timeline.postDelayed(this,200);
        }
    };

    private void seek(int ms){
        if(player==null) return;
        try {
            player.seekTo(ms,MediaPlayer.SEEK_CLOSEST);
            if(ended) play.setText(tr("Продолжить","Play"));
            ended=false;
        } catch(IllegalStateException ignored) { /* Surface was released. */ }
    }

    private void toggle(){
        if(player==null) return;
        if(video.isPlaying()){
            video.pause();
            position(video.getCurrentPosition());
            play.setText(tr("Продолжить","Play"));
        } else {
            if(ended) seek(0);
            video.start();
            applyRate();
            play.setText(tr("Пауза","Pause"));
        }
    }

    private void showRate(){
        speed.setText((rate==1?(UiLanguage.english()?"1.5":"1,5"):Integer.toString((int)RATES[rate]))+"×");
    }

    private void applyRate(){
        try {
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(RATES[rate]));
        } catch(IllegalArgumentException | IllegalStateException e){
            if(rate!=0) {
                try { player.setPlaybackParams(player.getPlaybackParams().setSpeed(1f)); }
                catch(IllegalArgumentException | IllegalStateException ignored) { speed.setEnabled(false); }
            }
            rate=0;
            showRate();
            Toast.makeText(activity,tr("Скорость недоступна","Speed unavailable"),Toast.LENGTH_SHORT).show();
        }
    }
}
