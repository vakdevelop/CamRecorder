package dev.vakdeveloper.camrecorder;

import android.app.AlertDialog;
import android.content.Context;
import android.view.ViewGroup;
import android.view.View;
import android.widget.Button;

/** Keep separate touch targets even on head units with borderless system actions. */
final class RecorderDialogBuilder extends AlertDialog.Builder {
    RecorderDialogBuilder(Context context) { super(context); }

    @Override public AlertDialog create() {
        AlertDialog dialog=super.create();
        dialog.setOnShowListener(ignored->{
            android.widget.TextView message=dialog.findViewById(android.R.id.message);
            if(message!=null) RecorderStyle.text(message,RecorderStyle.BODY);
            for(int id:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}) {
                Button button=dialog.getButton(id);
                if(button==null || button.getVisibility()!=View.VISIBLE) continue;
                RecorderStyle.action(button);
                if(button.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
                    ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)button.getLayoutParams();
                    int gap=Math.round(8*button.getResources().getDisplayMetrics().density);
                    lp.setMarginStart(gap);
                    lp.setMarginEnd(gap);
                    button.setLayoutParams(lp);
                }
            }
        });
        return dialog;
    }
}
