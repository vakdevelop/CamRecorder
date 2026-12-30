package dev.vakdeveloper.camrecorder;

import android.graphics.Typeface;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

/** Common touch targets, typography and action colours. */
final class RecorderStyle {
    static final int BODY=16, TITLE=20;
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private RecorderStyle() {}

    static void text(TextView view,int size) {
        view.setTypeface(size==TITLE?MEDIUM:Typeface.SANS_SERIF);
        view.setTextSize(size);
    }

    static final int BG=0xff101b21, PANEL=0xff223b46, TEXT=0xffedf6f7,
            PRIMARY=0xff82e3c8, DANGER=0xffffa78e, SECONDARY=0xff394951;

    static int dp(Context c,int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}

    static Button button(Context c,int color) {
        return button(c,color,false);
    }

    static Button close(Context c,View.OnClickListener listener) {
        Button b=button(c,SECONDARY);
        b.setText("×");
        b.setTextSize(28);
        b.setContentDescription(UiLanguage.show("Закрыть"));
        b.setPadding(0,0,0,0);
        b.setWidth(dp(c,52));
        b.setOnClickListener(listener);
        return b;
    }


    static void action(Button b,int color) {
        action(b,color,new int[][]{{-android.R.attr.state_enabled},{}},new int[]{0xff213038,color});
    }

    // Keep the same drawable attached when the recorder changes state without a touch.
    static Button recordingToggle(Context c) { return button(c,PRIMARY,true); }

    private static Button button(Context c,int color,boolean recording) {
        Button b=new Button(c,null,0);
        if(recording) action(b,PRIMARY,new int[][]{{-android.R.attr.state_enabled},{android.R.attr.state_activated},{}},
                new int[]{0xff213038,DANGER,PRIMARY});
        else action(b,color);
        return b;
    }

    private static void action(Button b,int color,int[][] states,int[] colors) {
        Context c=b.getContext();
        // Keep one shape attached for enabled, disabled and recording states.
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadius(dp(c,12));
        shape.setColor(new ColorStateList(states,colors));
        b.setBackgroundTintList(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x38ffffff),shape,null));
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                new int[]{0xff85979e,color==PRIMARY || color==DANGER?BG:TEXT}));
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(dp(c,52));
        b.setMinWidth(dp(c,52));
        b.setMinimumWidth(dp(c,52));
        b.setPadding(dp(c,18),dp(c,4),dp(c,18),dp(c,4));
        b.setAllCaps(false);
        b.setTypeface(MEDIUM);
        b.setTextSize(BODY);
        b.setLetterSpacing(0);
        b.setMinHeight(Math.round(52*b.getResources().getDisplayMetrics().density));
        b.setSingleLine(false);
        b.setMaxLines(2);
    }
}
