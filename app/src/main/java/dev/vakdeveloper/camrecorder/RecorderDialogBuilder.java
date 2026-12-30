package dev.vakdeveloper.camrecorder;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import static dev.vakdeveloper.camrecorder.RecorderStyle.*;

/** Retain platform listeners, keyboard navigation and scrolling content. */
final class RecorderDialogBuilder extends AlertDialog.Builder {
    private CharSequence heading;
    private boolean canClose=true, destructive, stop, passive;

    RecorderDialogBuilder(Context context) { super(context); }
    RecorderDialogBuilder destructive(){destructive=true;return this;}
    RecorderDialogBuilder transfer(){stop=true;passive=true;return this;}
    RecorderDialogBuilder automatic(){canClose=false;return this;}

    @Override public RecorderDialogBuilder setCancelable(boolean value){
        canClose=value;
        super.setCancelable(value);
        return this;
    }

    @Override public RecorderDialogBuilder setTitle(CharSequence title){
        heading=title;
        super.setTitle(title);
        return this;
    }

    @Override public AlertDialog create() {
        Context c=getContext();
        if(heading!=null){
            LinearLayout header=new LinearLayout(c);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPadding(dp(c,24),dp(c,12),dp(c,16),dp(c,12));
            TextView title=new TextView(c);
            text(title,TITLE);
            title.setTextColor(TEXT);
            title.setText(heading);
            title.setPadding(0,0,dp(c,12),0);
            header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            setCustomTitle(header);
            AlertDialog dialog=super.create();
            if(canClose) header.addView(close(c,v->dialog.cancel()));
            dialog.setOnShowListener(ignored->style(dialog));
            return dialog;
        }
        return super.create();
    }

    static void confirmDeletion(Context c,String title,String message,Runnable confirmed){
        confirm(c,title,message,UiLanguage.english()?"Delete":"Удалить",DANGER,confirmed);
    }

    static void confirm(Context c,String title,String message,String label,int color,Runnable confirmed){
        RecorderDialogBuilder builder=new RecorderDialogBuilder(c);
        if(color==DANGER) builder.destructive();
        builder.setTitle(title).setMessage(message)
                .setNegativeButton(UiLanguage.show("Отмена"),null)
                .setPositiveButton(label,(dialog,which)->confirmed.run()).show();
    }

    // Before onShow the original holds the initial text. Afterwards update the visible control.
    static Button control(AlertDialog dialog,int which) {
        return dialog.findViewById(dialog.getButton(which).getId());
    }

    private void style(AlertDialog dialog){
        Context c=dialog.getContext();
        GradientDrawable surface=new GradientDrawable();
        surface.setColor(BG);
        surface.setCornerRadius(dp(c,16));
        dialog.getWindow().setBackgroundDrawable(surface);
        TextView message=dialog.findViewById(android.R.id.message);
        if(message!=null){text(message,BODY);message.setTextColor(TEXT);}
        // Use the platform only to dispatch the original dialog callbacks and dismissal.
        java.util.List<Button> actions=new java.util.ArrayList<>();
        for(int id:new int[]{AlertDialog.BUTTON_NEUTRAL,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_POSITIVE}){
            Button b=dialog.getButton(id);
            if(b==null || b.getVisibility()!=View.VISIBLE) continue;
            actions.add(b);
        }
        if(actions.isEmpty()) return;
        if(!(actions.get(0).getParent() instanceof LinearLayout)) return;
        LinearLayout bar=(LinearLayout)actions.get(0).getParent();
        for(Button b:actions) if(b.getParent()!=bar) return;
        bar.removeAllViews();
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        bar.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,10));
        bar.setMinimumHeight(dp(c,72));
        bar.setBackgroundColor(BG);
        boolean space=false;
        for(Button original:actions){
            int id=original.getId();
            int color=id==android.R.id.button3?(stop?DANGER:PANEL):
                    id==android.R.id.button2 || passive?SECONDARY:destructive?DANGER:PRIMARY;
            Button b=button(c,color);
            b.setId(id);
            b.setText(original.getText());
            b.setEnabled(original.isEnabled());
            original.setSoundEffectsEnabled(false);
            b.setOnClickListener(v->original.performClick());
            if(!space && b.getId()!=android.R.id.button3){
                bar.addView(new Space(c),new LinearLayout.LayoutParams(0,1,1));
                space=true;
            }
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            lp.setMargins(dp(c,5),0,dp(c,5),0);
            bar.addView(b,lp);
            b.refreshDrawableState();
            b.jumpDrawablesToCurrentState();
        }
    }
}
