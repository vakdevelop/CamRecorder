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

    // Use app-owned controls here: some head units recolour the platform
    // positive button when a second dialog replaces the incident details.
    static void confirmDeletion(Context c,String title,String message,Runnable confirmed){
        LinearLayout panel=new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll=new ScrollView(c);
        TextView description=new TextView(c);
        text(description,BODY);
        description.setTextColor(TEXT);
        description.setText(message);
        description.setPadding(dp(c,24),dp(c,8),dp(c,24),dp(c,12));
        scroll.addView(description);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));

        LinearLayout bar=new LinearLayout(c);
        bar.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(c,16),dp(c,10),dp(c,16),dp(c,10));
        panel.addView(bar);
        Button cancel=new Button(c);
        action(cancel,SECONDARY);
        cancel.setText(UiLanguage.show("Отмена"));
        bar.addView(cancel);
        Button delete=new Button(c);
        action(delete,DANGER);
        delete.setText(UiLanguage.english()?"Delete":"Удалить");
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
        lp.setMarginStart(dp(c,12));
        bar.addView(delete,lp);

        AlertDialog dialog=new RecorderDialogBuilder(c).setTitle(title).setView(panel).create();
        cancel.setOnClickListener(v->dialog.cancel());
        delete.setOnClickListener(v->{
            if(!dialog.isShowing()) return;
            dialog.dismiss();
            confirmed.run();
        });
        dialog.show();
    }

    private void style(AlertDialog dialog){
        Context c=dialog.getContext();
        GradientDrawable surface=new GradientDrawable();
        surface.setColor(BG);
        surface.setCornerRadius(dp(c,16));
        dialog.getWindow().setBackgroundDrawable(surface);
        TextView message=dialog.findViewById(android.R.id.message);
        if(message!=null){text(message,BODY);message.setTextColor(TEXT);}
        // Keep the original buttons so listeners and progress updates continue to work.
        java.util.List<Button> actions=new java.util.ArrayList<>();
        for(int id:new int[]{AlertDialog.BUTTON_NEUTRAL,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_POSITIVE}){
            Button b=dialog.getButton(id);
            if(b==null || b.getVisibility()!=View.VISIBLE) continue;
            int color=id==AlertDialog.BUTTON_NEUTRAL?(stop?DANGER:PANEL):
                    id==AlertDialog.BUTTON_NEGATIVE || passive?SECONDARY:destructive?DANGER:PRIMARY;
            actions.add(b);
            action(b,color);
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
        for(Button b:actions){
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
