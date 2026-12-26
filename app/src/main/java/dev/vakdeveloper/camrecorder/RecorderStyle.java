package dev.vakdeveloper.camrecorder;

import android.graphics.Typeface;
import android.widget.Button;
import android.widget.TextView;

/** Use the platform palette and the same typography in the activity and dialogs. */
final class RecorderStyle {
    static final int BODY=16, TITLE=20;
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private RecorderStyle() {}

    static void text(TextView view,int size) {
        view.setTypeface(size==TITLE?MEDIUM:Typeface.SANS_SERIF);
        view.setTextSize(size);
    }

    static void action(Button b) {
        b.setAllCaps(false);
        b.setTypeface(MEDIUM);
        b.setTextSize(BODY);
        b.setLetterSpacing(0);
        b.setMinHeight(Math.round(52*b.getResources().getDisplayMetrics().density));
        b.setSingleLine(false);
        b.setMaxLines(2);
    }
}
