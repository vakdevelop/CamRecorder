package dev.vakdeveloper.camrecorder;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.Button;

/** Keep separate touch targets even on head units with borderless system actions. */
final class RecorderDialogBuilder extends AlertDialog.Builder {
    RecorderDialogBuilder(Context context) { super(context); }

    @Override public AlertDialog create() {
        AlertDialog dialog=super.create();
        dialog.setOnShowListener(ignored->{
            for(int id:new int[]{-1,-2,-3}) {
                Button button=dialog.getButton(id);
                if(button==null || button.getVisibility()!=View.VISIBLE) continue;
                float dp=button.getResources().getDisplayMetrics().density;
                int gap=Math.round(5*dp);
                GradientDrawable fill=new GradientDrawable();
                fill.setCornerRadius(8*dp);
                boolean stop="Остановить".contentEquals(button.getText());
                fill.setColor(stop?0xff962f32:id==AlertDialog.BUTTON_POSITIVE?0xff00695c:0xff36465a);
                RippleDrawable ripple=new RippleDrawable(ColorStateList.valueOf(0x44ffffff),fill,null);
                button.setBackground(new android.graphics.drawable.InsetDrawable(ripple,gap));
                button.setPadding(3*gap,2*gap,3*gap,2*gap);
                button.setMinHeight(Math.round(56*dp));
                button.setAllCaps(false);
                button.setTextSize(16);
                button.setTextColor(0xffffffff);
                button.setSingleLine(false);
                button.setMaxLines(3);
            }
        });
        return dialog;
    }
}
