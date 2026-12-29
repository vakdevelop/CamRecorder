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

    static Button close(Context c,View.OnClickListener listener) {
        Button b=new Button(c);
        action(b,SECONDARY);
        b.setText("×");
        b.setTextSize(28);
        b.setContentDescription(UiLanguage.show("Закрыть"));
        b.setPadding(0,0,0,0);
        b.setWidth(dp(c,52));
        b.setOnClickListener(listener);
        return b;
    }

    static void action(Button b) {action(b,PANEL);}

    static void action(Button b,int color) {
        Context c=b.getContext();
        int[][] states={{-android.R.attr.state_enabled},{}};
        android.graphics.drawable.StateListDrawable shape=new android.graphics.drawable.StateListDrawable();
        for(int i=0;i<states.length;i++){
            GradientDrawable fill=new GradientDrawable();
            fill.setCornerRadius(dp(c,12));
            fill.setColor(i==0?0xff213038:color);
            shape.addState(states[i],fill);
        }
        b.setBackgroundTintList(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x38ffffff),shape,null));
        b.setTextColor(new ColorStateList(states,new int[]{0xff85979e,color==PRIMARY || color==DANGER?BG:TEXT}));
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
