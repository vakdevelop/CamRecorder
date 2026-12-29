package dev.vakdeveloper.camrecorder;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import static dev.vakdeveloper.camrecorder.UiLanguage.show;

final class ArchiveDialog {
    private static SharedPreferences prefs(Activity a){return a.getSharedPreferences("recorder",Context.MODE_PRIVATE);}
    private static final class SavedClip {
        final String name, source;
        final long size, modified;
        boolean onHu;
        String location,stamp,amount,duration;
        boolean loading;
        String label() { return location+"  ·  "+stamp+"  ·  "+amount; }

        SavedClip(String name,String source,long size) {
            this.name=name;
            this.source=source;
            this.size=size;
            modified=source.startsWith("content:")?0:new File(source).lastModified();
        }
        boolean protectedClip() { return name.endsWith("-save.mp4"); }
        boolean sample(ClipStore store) { return store.samples().equals(new File(source).getParentFile()); }
        boolean local(ClipStore store) {
            return sample(store) || store.internal().equals(new File(source).getParentFile());
        }
    }

    private static final class ArchiveRow {
        final SavedClip clip;
        final List<IncidentArchive> copies=new ArrayList<>();
        final boolean combined;

        ArchiveRow(SavedClip clip,boolean combined) {
            this.clip=clip;
            this.combined=combined;
        }

        String location() {
            if(!combined) return clip==null?IncidentDialogs.location(copies.get(0)):clip.location;
            if(clip!=null) return "("+clip.location+")";
            Set<String> locations=new LinkedHashSet<>();
            for(IncidentArchive day:copies) locations.add("("+IncidentDialogs.location(day)+")");
            return String.join(" ",locations);
        }
    }

    private static List<ArchiveRow> archivePage(List<IncidentArchive> days,List<SavedClip> files,Boolean onHu) {
        Map<String,ArchiveRow> events=new LinkedHashMap<>();
        for(IncidentArchive day:days) {
            if(onHu!=null && onHu!=IncidentDialogs.local(day)) continue;
            events.computeIfAbsent(day.name,k->new ArchiveRow(null,onHu==null)).copies.add(day);
        }
        List<ArchiveRow> rows=new ArrayList<>(events.values());
        for(SavedClip clip:files)
            if(onHu==null || onHu==clip.onHu) rows.add(new ArchiveRow(clip,onHu==null));
        return rows;
    }

    private final Activity a;
    private final ClipStore store;
    private final boolean en=UiLanguage.english();
    private final int dp;
    private final Set<SavedClip> selected=new LinkedHashSet<>();
    private final List<List<ArchiveRow>> pages=new ArrayList<>();
    private final List<File> disks=new ArrayList<>();
    private final List<long[]> usage=new ArrayList<>();
    private final List<SavedClip> files=new ArrayList<>();
    private IncidentDialogs.Index incidents;
    private AlertDialog dialog;
    private LinearLayout tabs,meters,buttons,deletions;
    private TextView empty,summary;
    private Button selectAll,cancelSelection;
    private ListView list;
    private Rows adapter;
    private int page;
    private boolean selecting;
    private static final int ALL=0,HU=1,USB=2,RED=0xffff938d,GOLD=0xffffb38a;
    private String tr(String ru,String eng){return en?eng:ru;}

    static void open(Activity a) {
        ArchiveDialog screen=new ArchiveDialog(a);
        new Thread(()->{
            try { screen.load(); a.runOnUiThread(screen::display); }
            catch(RuntimeException e) {
                android.util.Log.w("CamRecorder","Archive",e);
                a.runOnUiThread(()->Toast.makeText(a,screen.tr("Архив недоступен","Archive unavailable"),Toast.LENGTH_LONG).show());
            }
        },"Read archive").start();
    }

    private ArchiveDialog(Activity a) {
        this.a=a;
        store=new ClipStore(a);
        dp=Math.round(8*a.getResources().getDisplayMetrics().density);
        page=prefs(a).getInt("archiveTab",ALL);
    }

    private void load() {
        Map<String,SavedClip> all=new HashMap<>();
        for(File file:store.completed())
            all.putIfAbsent(file.getAbsolutePath(),new SavedClip(file.getName(),file.getAbsolutePath(),file.length()));
        incidents=new IncidentDialogs.Index(a);
        try {
            UsbFolder usb=UsbFolder.destination(a);
            if(usb!=null) for(ArchiveDirectory.Entry file:VideoArchive.archivedClips(usb))
                all.putIfAbsent(file.contentUri(),new SavedClip(file.name(),file.contentUri(),file.size()));
        } catch(IOException | RuntimeException e) { android.util.Log.w("CamRecorder","USB",e); }
        files.addAll(all.values());
        files.sort(Comparator.comparing(SavedClip::protectedClip).reversed()
                .thenComparing(c->c.name,ClipNames.ORDER.reversed()));
        java.time.format.DateTimeFormatter date=java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy   HH:mm:ss");
        for(SavedClip clip:files) {
            clip.onHu=clip.local(store);
            clip.location=show(clip.sample(store)?"ГУ · пробный":clip.onHu?"ГУ":"USB");
            clip.stamp=date.format(VideoArchive.started(clip.name))+
                    (ClipNames.index(clip.name)>1?"  №"+ClipNames.index(clip.name):"")+
                    (clip.protectedClip()?tr("  ·  Защищён","  ·  Protected"):"");
            clip.amount=IncidentDialogs.size(clip.size);
        }
        pages.add(archivePage(incidents.days,files,null));
        pages.add(archivePage(incidents.days,files,true));
        pages.add(archivePage(incidents.days,files,false));
        disks.add(a.getFilesDir());
        for(RecorderStorage.Drive drive:RecorderStorage.drives(a)) {
            File root=drive.root;
            for(File path:drive.paths) if(path.isDirectory()){root=path;break;}
            if(root!=null) disks.add(root);
        }
        for(File root:disks) usage.add(new long[]{root.getTotalSpace(),root.getUsableSpace()});
    }

    private TextView text(int size) {
        TextView t=new TextView(a);
        RecorderStyle.text(t,size);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    private void display() {
        if(a.isDestroyed() || a.isFinishing()) return;
        incidents.warn(a);
        android.graphics.Rect bounds=new android.graphics.Rect();
        a.getWindow().getDecorView().getWindowVisibleDisplayFrame(bounds);
        LinearLayout panel=new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable surface=new GradientDrawable();
        surface.setCornerRadius(2*dp);
        surface.setColor(RecorderStyle.BG);
        panel.setBackground(surface);
        panel.setPadding(2*dp,dp,2*dp,dp);
        LinearLayout top=new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(9*dp);
        TextView title=text(RecorderStyle.TITLE);
        title.setText(show("Архив"));
        title.setPadding(dp,0,3*dp,0);
        top.addView(title);
        selectAll=archiveAction(top,"",dp,()->{
            boolean clear=selected.size()==clipCount();
            selected.clear();
            if(!clear) for(ArchiveRow row:pages.get(page)) if(row.clip!=null) selected.add(row.clip);
            refreshActions();
        });
        summary=text(RecorderStyle.BODY);
        top.addView(summary,new LinearLayout.LayoutParams(0,-2,1));
        cancelSelection=archiveAction(top,show("Отмена"),dp,()->selectMode(false));
        RecorderStyle.action(cancelSelection,RecorderStyle.SECONDARY);
        top.addView(RecorderStyle.close(a,v->dialog.dismiss()));
        top.setPadding(0,0,dp,dp);
        panel.addView(top);
        tabs=new LinearLayout(a);
        panel.addView(tabs);
        String[] titles={tr("Все","All"),tr("ГУ","HU"),"USB"};
        for(int i=0;i<3;i++) {
            int target=i;
            Button tab=storageTab(a,titles[i],pages.get(i).size(),dp);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,7*dp,1);
            lp.setMargins(dp/2,0,dp/2,0);
            tabs.addView(tab,lp);
            tab.setOnClickListener(v->switchTo(target));
        }
        meters=new LinearLayout(a);
        meters.setPadding(0,dp,0,dp);

        list=new ListView(a);
        adapter=new Rows();
        list.setAdapter(adapter);
        empty=text(RecorderStyle.BODY);
        empty.setGravity(Gravity.CENTER);
        FrameLayout center=new FrameLayout(a);
        center.addView(list);
        center.addView(empty);
        list.setEmptyView(empty);
        panel.addView(center,new LinearLayout.LayoutParams(-1,0,1));
        panel.addView(meters);
        HorizontalScrollView scroll=new HorizontalScrollView(a);
        scroll.setFillViewport(true);
        buttons=new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(buttons);
        panel.addView(scroll);
        dialog=new AlertDialog.Builder(a).create();
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=KeyEvent.KEYCODE_BACK || !selecting) return false;
            if(event.getAction()==KeyEvent.ACTION_UP) selectMode(false);
            return true;
        });
        list.setOnItemClickListener((p,v,i,id)->{
            ArchiveRow row=adapter.getItem(i);
            if(row.clip==null) IncidentDialogs.showCopies(a,row.copies,dialog);
            else if(selecting) toggle(row.clip);
            else menu(row);
        });
        list.setOnItemLongClickListener((p,v,i,id)->{
            SavedClip clip=adapter.getItem(i).clip;
            if(clip==null) return false;
            if(!selecting) selectMode(true);
            toggle(clip);
            return true;
        });
        switchTo(page==USB && !usbAvailable()?ALL:page);
        dialog.show();
        dialog.setContentView(panel);
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.getWindow().setLayout(Math.round(bounds.width()*.9f),Math.round(bounds.height()*.9f));
        loadDurations();
    }

    private boolean usbAvailable(){return incidents.mounted || !pages.get(USB).isEmpty();}

    private void switchTo(int index) {
        page=index;
        prefs(a).edit().putInt("archiveTab",page).apply();
        for(int i=0;i<3;i++) tabs.getChildAt(i).setSelected(i==page);
        meters.removeAllViews();
        for(int i=0;i<usage.size();i++) {
            if((page==HU && i>0) || (page==USB && i==0)) continue;
            meter(i==0?tr("ГУ","HU"):"USB"+(usage.size()>2?" "+i:""),usage.get(i));
        }
        if(page!=HU && usage.size()==1) meter("USB",new long[]{0,0});
        empty.setText(page==HU?tr("В памяти ГУ нет записей","No recordings on HU"):
                page==USB?tr("На USB нет записей","No recordings on USB"):show("Завершённых роликов пока нет."));
        adapter.setRows(pages.get(page));
        list.setSelection(0);
        selectMode(false);
    }

    private void meter(String name,long[] space) {
        LinearLayout box=new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp,dp,dp,dp);
        TextView label=text(RecorderStyle.BODY);
        long total=space[0], used=Math.max(0,total-space[1]);
        int pct=total>0?(int)(100.0*used/total):0;
        label.setText(name+"   ·   "+(total==0?(name.equals("USB") && !usbAvailable()?tr("Не подключён","Disconnected"):tr("Нет данных","Unavailable")):
                String.format(Locale.ROOT,tr("Свободно %.1f из %.1f ГиБ   ·   занято %d%%","%.1f of %.1f GiB free   ·   %d%% used"),
                        space[1]/1073741824.,total/1073741824.,pct)));
        box.addView(label);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(pct>=90?RED:pct>=75?0xffffce66:0xff72d5ab));
        bar.setProgress(pct);
        box.addView(bar,new LinearLayout.LayoutParams(-1,2*dp));
        meters.addView(box,new LinearLayout.LayoutParams(0,-2,1));
    }
    private void loadDurations() {
        java.util.concurrent.ExecutorService reader=java.util.concurrent.Executors.newSingleThreadExecutor();
        dialog.setOnDismissListener(d->reader.shutdownNow());
        adapter.reader=reader;
        adapter.notifyDataSetChanged();
    }

    private String duration(SavedClip clip) {
        if(clip.source.startsWith("content:")) {
            android.media.MediaMetadataRetriever r=new android.media.MediaMetadataRetriever();
            try {
                r.setDataSource(a,Uri.parse(clip.source));
                return formatMs(Long.parseLong(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)));
            } catch(RuntimeException ignored){return "—";}
            finally{try{r.release();}catch(Exception ignored){}}
        }
        return formatMs(ClipStore.mediaDuration(new File(clip.source)));
    }

    private static String formatMs(long ms) {
        if(ms<=0) return "—";
        long s=Math.max(1,(ms+500)/1000);
        return String.format(Locale.ROOT,"%02d:%02d",s/60,s%60);
    }

    private final class Rows extends BaseAdapter {
        java.util.concurrent.ExecutorService reader;
        final List<ArchiveRow> rows=new ArrayList<>();
        int events;
        void setRows(List<ArchiveRow> items) {
            rows.clear();
            events=0;
            for(ArchiveRow row:items) {
                // Each section starts with a non-interactive heading.
                if(rows.isEmpty() || (row.clip!=null && rows.get(rows.size()-1).clip==null)) rows.add(null);
                if(row.clip==null) events++;
                rows.add(row);
            }
            notifyDataSetChanged();
        }
        public int getCount(){return rows.size();}
        public ArchiveRow getItem(int i){return rows.get(i);}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return getItem(i)==null?0:1;}
        public boolean areAllItemsEnabled(){return false;}
        public boolean isEnabled(int i){return getItem(i)!=null && (!selecting || getItem(i).clip!=null);}
        public View getView(int i,View recycled,ViewGroup parent) {
            ArchiveRow item=getItem(i);
            if(item==null) {
                boolean incident=i==0 && events>0;
                TextView header=recycled==null?text(RecorderStyle.BODY):(TextView)recycled;
                header.setPadding(2*dp,dp,dp,dp);
                header.setTextColor(incident?GOLD:0xff9cdad6);
                header.setBackgroundColor(0x22000000);
                header.setText((incident?tr("Происшествия","Incidents"):tr("Записи","Recordings"))+
                        "  ·  "+(incident?events:clipCount()));
                return header;
            }
            LinearLayout row=(LinearLayout)recycled;
            if(row==null) {
                row=new LinearLayout(a);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(8*dp);
                row.setPadding(2*dp,dp/2,2*dp,dp/2);
                CheckBox check=new CheckBox(a);
                check.setClickable(false);
                check.setFocusable(false);
                row.addView(check);
                for(int weight:new int[]{3,6,3,2}) {
                    TextView t=text(RecorderStyle.BODY);
                    if(weight==2)t.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                    row.addView(t,new LinearLayout.LayoutParams(0,-2,weight));
                }
            }
            CheckBox check=(CheckBox)row.getChildAt(0);
            TextView location=(TextView)row.getChildAt(1), stamp=(TextView)row.getChildAt(2),
                    length=(TextView)row.getChildAt(3), amount=(TextView)row.getChildAt(4);
            boolean event=item.clip==null;
            check.setVisibility(selecting && !event?View.VISIBLE:View.GONE);
            check.setChecked(selected.contains(item.clip));
            location.setVisibility(page==ALL?View.VISIBLE:View.GONE);
            location.setText(item.location());
            row.setBackgroundColor(event?0x16ff9c54:check.isChecked()?0x2963d3cc:0);
            stamp.setTextColor(event?GOLD:0xffeeeeee);
            if(event) {
                IncidentArchive day=item.copies.get(0);
                stamp.setText(IncidentDialogs.label(day));
                length.setText(item.copies.size()>1?tr("Копий: ","Copies: ")+item.copies.size():
                        tr("Файлов: ","Files: ")+day.clips.size());
                amount.setText(item.copies.size()>1?tr("Открыть  ›","Open  ›"):IncidentDialogs.size(day.bytes));
            } else {
                SavedClip clip=item.clip;
                stamp.setText(clip.stamp);
                amount.setText(clip.amount);
                length.setText(clip.duration==null?"…":clip.duration);
                if(reader!=null && !reader.isShutdown() && clip.duration==null && !clip.loading) {
                    clip.loading=true;
                    reader.execute(()->{
                        String value=duration(clip);
                        a.runOnUiThread(()->{
                            clip.duration=value;
                            if(dialog.isShowing()) notifyDataSetChanged();
                        });
                    });
                }
            }
            return row;
        }
    }

    private int clipCount(){return pages.get(page).size()-adapter.events;}

    private void selectMode(boolean active) {
        selecting=active;
        selected.clear();
        for(int i=0;i<3;i++) tabs.getChildAt(i).setEnabled(!active && (i!=USB || usbAvailable()));
        selectAll.setVisibility(active?View.VISIBLE:View.GONE);
        cancelSelection.setVisibility(active?View.VISIBLE:View.GONE);
        refreshActions();
    }

    private void toggle(SavedClip clip) {
        if(!selected.add(clip)) selected.remove(clip);
        refreshActions();
    }

    private void action(LinearLayout group,String name,boolean enabled,Runnable run) {
        Button button=archiveAction(group,name,dp,run);
        button.setEnabled(enabled);
        if(group==deletions) RecorderStyle.action(button,RecorderStyle.DANGER);
    }

    private void refreshActions() {
        adapter.notifyDataSetChanged();
        buttons.removeAllViews();
        ((View)buttons.getParent()).scrollTo(0,0);
        List<ArchiveRow> rows=pages.get(page);
        List<SavedClip> hu=new ArrayList<>(),usb=new ArrayList<>();
        long bytes=0;
        for(ArchiveRow row:rows) {
            if(row.clip==null || (selecting && !selected.contains(row.clip))) continue;
            (row.clip.onHu?hu:usb).add(row.clip);
            bytes+=row.clip.size;
        }
        selectAll.setText(selected.size()==clipCount()?tr("Снять выбор","Deselect all"):tr("Выбрать все","Select all"));
        summary.setText(selecting?tr("Выбрано: ","Selected: ")+selected.size()+"   ·   "+IncidentDialogs.size(bytes):"");
        boolean any=!hu.isEmpty() || !usb.isEmpty();
        LinearLayout left=new LinearLayout(a);
        LinearLayout transfers=new LinearLayout(a);
        deletions=new LinearLayout(a);
        deletions.setGravity(Gravity.END);
        if(selecting) action(left,tr("В происшествия","Save incident"),any,()->save(new ArrayList<>(selected)));
        else action(left,tr("Выбор роликов","Select clips"),any,()->selectMode(true));
        String transferPrefix=selecting?"":tr("Все ","All ");
        if(page!=USB)
            action(transfers,transferPrefix+tr("ГУ → USB","HU → USB"),!hu.isEmpty() && usbAvailable(),()->transfer(hu,false));
        if(page!=HU)
            action(transfers,transferPrefix+tr("USB → ГУ","USB → HU"),!usb.isEmpty(),()->transfer(usb,true));
        if(selecting) {
            action(deletions,tr("Удалить выбранные","Delete selected"),any,()->confirmClear(a,dialog,store,selectedRows(),page,false));
        } else {
            action(deletions,tr("Удалить все  ▾","Delete all  ▾"),any || adapter.events>0,()->deleteMenu(rows));
        }
        // Equal side widths center the transfer group regardless of the action labels.
        left.measure(0,0);
        deletions.measure(0,0);
        int side=Math.max(left.getMeasuredWidth(),deletions.getMeasuredWidth());
        buttons.addView(left,new LinearLayout.LayoutParams(side,-2,1));
        buttons.addView(transfers);
        buttons.addView(deletions,new LinearLayout.LayoutParams(side,-2,1));
    }

    private void deleteMenu(List<ArchiveRow> rows) {
        LinearLayout choices=new LinearLayout(a);
        choices.setOrientation(LinearLayout.VERTICAL);
        choices.setPadding(dp/2,dp/2,dp/2,dp/2);
        PopupWindow menu=new PopupWindow(choices,-2,-2,true);
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(RecorderStyle.BG);
        bg.setCornerRadius(dp*2);
        menu.setBackgroundDrawable(bg);
        menu.setElevation(dp*2);
        menu.setOutsideTouchable(true);
        for(boolean events:new boolean[]{false,true}){
            String label=events?tr("Удалить все происшествия","Delete all incidents"):
                    tr("Удалить все записи","Delete all recordings");
            Button b=archiveAction(choices,label,dp,()->{
                menu.dismiss();
                confirmClear(a,dialog,store,rows,page,events);
            });
            b.getLayoutParams().width=-1;
            b.setEnabled(events?adapter.events>0:clipCount()>0);
        }
        choices.measure(0,0);
        menu.setWidth(choices.getMeasuredWidth());
        menu.setHeight(choices.getMeasuredHeight());
        menu.showAsDropDown(deletions.getChildAt(0),0,0,Gravity.END);
    }

    private List<ArchiveRow> selectedRows() {
        List<ArchiveRow> result=new ArrayList<>();
        for(ArchiveRow row:pages.get(page)) if(selected.contains(row.clip)) result.add(row);
        return result;
    }

    private void menu(ArchiveRow row) {
        SavedClip clip=row.clip;
        LinearLayout options=new LinearLayout(a);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp,0,dp,dp);
        AlertDialog menu=new RecorderDialogBuilder(a).destructive().setTitle(clip.label()).setView(options)
                .setNegativeButton(show("Отмена"),null)
                .setPositiveButton(tr("Удалить","Delete"),(d,i)->
                        confirmClear(a,dialog,store,Collections.singletonList(row),page,false)).create();
        String[] names={tr("Воспроизвести","Play"),clip.onHu?tr("ГУ → USB","HU → USB"):tr("USB → ГУ","USB → HU"),
                tr("Копировать в происшествия","Copy to incidents"),show("Сохранить как…")};
        for(int i=0;i<names.length;i++) {
            int which=i;
            Button b=archiveAction(options,names[i],dp,()->{
                menu.dismiss();
                switch(which) {
                    case 0: IncidentDialogs.player(a,clip.source.startsWith("content:")?Uri.parse(clip.source):
                            Uri.fromFile(new File(clip.source)),null); break;
                    case 1: transfer(Collections.singletonList(clip),!clip.onHu); break;
                    case 2: save(Collections.singletonList(clip)); break;
                    case 3: selectExport(a,clip); break;
                }
            });
            b.getLayoutParams().width=-1;
            b.setGravity(Gravity.CENTER);
            b.setPadding(2*dp,0,2*dp,0);
            if(i==1 && clip.onHu && !usbAvailable()) b.setEnabled(false);
        }
        menu.show();
    }
    private void transfer(List<SavedClip> clips,boolean reverse) {
        Map<File,long[]> paths=new LinkedHashMap<>();
        long bytes=0;
        for(SavedClip clip:clips) {
            if(clip.source.startsWith("content:")) {
                Toast.makeText(a,tr("Для этого файла используйте «Сохранить как…»","Use Save as for this file"),Toast.LENGTH_LONG).show();
                return;
            }
            paths.put(new File(clip.source),new long[]{clip.size,clip.modified});
            bytes+=clip.size;
        }
        String title=reverse?tr("USB → ГУ","USB → HU"):tr("ГУ → USB","HU → USB");
        String warning=tr("Оригиналы будут удалены только после проверки копий.",
                "Originals will be deleted only after copies are verified.");
        if(reverse) warning+=tr("\nФайлы попадут в пробные записи ГУ. В памяти останется не менее 512 МиБ.",
                "\nFiles go to HU test recordings. At least 512 MiB will remain free.");
        new RecorderDialogBuilder(a).setTitle(title)
            .setMessage(tr("Роликов: ","Clips: ")+clips.size()+"  ·  "+IncidentDialogs.size(bytes)+"\n\n"+warning)
            .setNegativeButton(show("Отмена"),null)
            .setPositiveButton(tr("Переместить","Move"),(d,i)->{dialog.dismiss();moveAll(a,reverse,paths);}).show();
    }

    private void save(List<SavedClip> clips) {
        String location=clips.stream().allMatch(c->c.onHu)?tr("ГУ","HU"):
                clips.stream().noneMatch(c->c.onHu)?"USB":tr("ГУ и USB","HU and USB");
        new RecorderDialogBuilder(a).setTitle(tr("Копировать в происшествия","Copy to incidents"))
                .setMessage(location+"  ·  "+tr("Роликов: ","Clips: ")+clips.size()+"\n\n"+
                        tr("Копии сохранятся на тех же носителях. Оригиналы останутся в архиве.",
                           "Copies will stay on their respective drives. Originals will remain in the archive."))
                .setNegativeButton(show("Отмена"),null)
                .setPositiveButton(tr("Копировать","Copy"),(d,i)->copyIncident(clips)).show();
    }

    private void copyIncident(List<SavedClip> clips) {
        dialog.dismiss();
        ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(clips.size());
        AlertDialog status=new RecorderDialogBuilder(a).setTitle(tr("Копирование в происшествия","Saving incident"))
                .setView(progress).setCancelable(false).show();
        java.time.LocalDateTime at=java.time.LocalDateTime.now();
        ArchiveService.incidentTask(()->{
            int done=0;
            String folder=IncidentRequest.FOLDER.format(at);
            Map<File,ArchiveDirectory> drives=new HashMap<>();
            try {
                for(RecorderStorage.Drive drive:RecorderStorage.drives(a))
                    for(File root:drive.paths) if("Records".equals(root.getName()) && root.isDirectory())
                        drives.put(root,new ArchiveDirectory.Direct(root,true));
            } catch(RuntimeException e) {android.util.Log.w("CamRecorder","USB",e);}
            for(SavedClip clip:clips) {
                try {
                    ArchiveDirectory usb=null;
                    ArchiveDirectory.Entry source;
                    if(clip.source.startsWith("content:")) {
                        usb=UsbFolder.destination(a);
                        if(usb==null) throw new IOException("USB");
                        source=usb.find(clip.name);
                        if(source==null || !clip.source.equals(source.contentUri())) throw new IOException("USB");
                    } else {
                        File file=new File(clip.source);
                        if(!file.isFile() || file.lastModified()!=clip.modified ||
                                java.nio.file.Files.isSymbolicLink(file.toPath()) ||
                                java.nio.file.Files.isSymbolicLink(file.getParentFile().toPath())) throw new IOException(clip.name);
                        if(!clip.onHu) {
                            usb=drives.get(file.getParentFile());
                            if(usb==null) throw new IOException("USB");
                        }
                        source=new ArchiveDirectory.DirectEntry(file);
                    }
                    if(source.size()!=clip.size) throw new IOException(clip.name);
                    VideoArchive.forDestination(store.internal(),usb,VideoArchive.DEFAULT_DAYS,at,s->{})
                            .saveSelected(source,clip.onHu,folder);
                    done++;
                    if(clip.onHu) ArchiveService.invalidateBackup();
                } catch(IOException | RuntimeException e) {
                    android.util.Log.w("CamRecorder","Save incident",e);
                }
                progress.post(()->progress.incrementProgressBy(1));
            }
            int count=done;
            a.runOnUiThread(()->{
                if(a.isDestroyed() || a.isFinishing()) return;
                status.dismiss();
                Toast.makeText(a,tr("Сохранено: ","Saved: ")+count+tr(" из "," of ")+clips.size(),Toast.LENGTH_LONG).show();
                open(a);
            });
        });
    }

    static void deleteEvent(Activity a,AlertDialog dialog,IncidentArchive event) {
        ArchiveRow row=new ArchiveRow(null,false);
        row.copies.add(event);
        confirmClear(a,dialog,new ClipStore(a),Collections.singletonList(row),IncidentDialogs.local(event)?HU:USB,true);
    }

    private static Button storageTab(Activity a,String title,int count,int dp) {
        Button tab=new Button(a,null,android.R.attr.buttonBarButtonStyle);
        RecorderStyle.action(tab);
        tab.setPadding(dp,0,dp,0);
        tab.setText(title+"  ·  "+count);
        tab.setGravity(Gravity.CENTER);
        int accent=RecorderStyle.PRIMARY;
        int[] selected={android.R.attr.state_selected};
        int[] normal={};
        tab.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},selected,normal},new int[]{0xff909090,accent,0xffdddddd}));
        android.graphics.drawable.StateListDrawable states=new android.graphics.drawable.StateListDrawable();
        states.addState(selected,tabSurface(accent,true,dp));
        states.addState(normal,tabSurface(accent,false,dp));
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),states,null));
        return tab;
    }

    private static android.graphics.drawable.Drawable tabSurface(int accent,boolean selected,int dp) {
        GradientDrawable surface=new GradientDrawable();
        surface.setCornerRadii(new float[]{dp,dp,dp,dp,0,0,0,0});
        surface.setColor(selected?(accent & 0xffffff)|0x24000000:0x0dffffff);
        android.graphics.drawable.LayerDrawable layers=new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{surface,new android.graphics.drawable.ColorDrawable(selected?accent:0)});
        layers.setLayerHeight(1,Math.max(2,dp*3/8));
        layers.setLayerGravity(1,Gravity.BOTTOM|Gravity.FILL_HORIZONTAL);
        return layers;
    }

    private static Button archiveAction(LinearLayout row,String title,int gap,Runnable action){
        Button b=new Button(row.getContext(),null,android.R.attr.buttonBarButtonStyle);
        RecorderStyle.action(b);
        b.setText(title);
        b.setSingleLine();
        b.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
        lp.setMargins(gap,gap/2,gap,gap/2);
        row.addView(b,lp);
        return b;
    }

    private static void confirmClear(Activity a,AlertDialog dialog,ClipStore store,List<ArchiveRow> items,int page,boolean events) {
        boolean en=UiLanguage.english();
        List<IncidentArchive> days=new ArrayList<>();
        Map<String,SavedClip> clips=new HashMap<>();
        long bytes=0;
        int hu=0,usb=0;
        for(ArchiveRow row:items) {
            if(events) {
                for(IncidentArchive day:row.copies) {
                    days.add(day);
                    bytes+=day.bytes;
                    if(IncidentDialogs.local(day)) hu+=day.clips.size(); else usb+=day.clips.size();
                }
            } else if(row.clip!=null) {
                clips.put(row.clip.source,row.clip);
                bytes+=row.clip.size;
                if(row.clip.onHu) hu++; else usb++;
            }
        }
        int total=hu+usb;
        if(total==0) return;
        String title=events?(en?"Delete incidents":"Удалить происшествия"):(en?"Delete recordings":"Удалить записи");
        String message=(en?"Permanently delete files":"Безвозвратно удалить файлы")+" ("+IncidentDialogs.size(bytes)+")?\n\n"+
                (hu>0?(en?"HU":"ГУ")+" · "+hu+"\n":"")+(usb>0?"USB · "+usb+"\n":"")+"\n"+
                (events?(en?"Regular recordings will be kept.":"Обычные записи останутся."):
                        (en?"Incidents and the active recording will be kept.":"Происшествия и текущая запись останутся."));
        if(hu>0) message+=en?"\nLinked copies may reduce the space freed.":"\nЕсли у файлов есть связанные копии, освободится меньше места.";
        if(events && page==USB && prefs(a).getBoolean(ArchiveService.BACKUP_KEY,true))
            message+=en?"\nCopies on the head unit can be backed up to USB again.":
                    "\nКопии из ГУ могут снова появиться на USB.";
        if(ArchiveService.busy()) message+=en?"\nAny ongoing transfer will stop.":"\nЕсли идёт перенос, он остановится.";
        new RecorderDialogBuilder(a).destructive().setTitle(title).setMessage(message).setNegativeButton(show("Отмена"),null)
            .setPositiveButton(en?"Delete":"Удалить",(d,i)->{
                dialog.dismiss();
                AlertDialog progress=new RecorderDialogBuilder(a).setTitle(title)
                        .setMessage(en?"Deleting files…":"Удаление файлов…").setCancelable(false).show();
                ArchiveService.deleteTask(()->{
                    String result;
                    try {
                        if(VideoArchive.hasIncident(store.internal())) {
                            result=en?"Wait for the incident to be saved":"Дождитесь сохранения происшествия";
                        } else {
                            int deleted=events?IncidentDialogs.deleteChecked(a,days):deleteClips(a,store,clips,page);
                            result=(en?"Deleted ":"Удалено · ")+deleted+(en?" of ":" из ")+total;
                        }
                    } catch(IOException | RuntimeException e) {
                        result=en?"Deletion incomplete. Check the archive.":"Удаление не завершено. Проверьте архив.";
                        android.util.Log.w("CamRecorder","Удаление из архива",e);
                    }
                    String notice=result;
                    a.runOnUiThread(()->{
                        if(a.isFinishing() || a.isDestroyed()) return;
                        progress.dismiss();
                        Toast.makeText(a,notice,Toast.LENGTH_LONG).show();
                        open(a);
                    });
                });
            }).show();

    }

    private static int deleteClips(Activity a,ClipStore store,Map<String,SavedClip> selected,int page) throws IOException {
        int count=0;
        List<File> local=new ArrayList<>();
        for(File file:store.completed()) {
            SavedClip clip=selected.get(file.getAbsolutePath());
            if(clip==null || clip.size!=file.length() || clip.modified!=file.lastModified()) continue;
            if(clip.onHu) local.add(file);
            else if(!VideoArchive.hasIncident(store.internal()) && !VideoArchive.isUsbActive(clip.name)
                    && !java.nio.file.Files.isSymbolicLink(file.getParentFile().toPath()) && file.delete()) count++;
        }
        if(page!=HU && selected.keySet().stream().anyMatch(key->key.startsWith("content:"))) {
            UsbFolder usb=UsbFolder.destination(a);
            if(usb!=null) for(ArchiveDirectory.Entry entry:VideoArchive.archivedClips(usb)) {
                SavedClip clip=selected.get(entry.contentUri());
                if(clip!=null && clip.name.equals(entry.name()) && clip.size==entry.size()
                        && !VideoArchive.hasIncident(store.internal()) && !VideoArchive.isUsbActive(clip.name)
                        && entry.delete()) count++;
            }
        }
        return count+VideoArchive.clearLocal(store.internal(),store.samples(),local);
    }

    private static void moveAll(Activity a,boolean reverse,Map<File,long[]> paths) {
        ManualTransfer job;
        try { job=ArchiveService.transferAll(a,reverse,paths); }
        catch (RuntimeException e) {
            Toast.makeText(a,show("Ошибка переноса · "+HardwareDiagnostics.error(e)),Toast.LENGTH_LONG).show();
            return;
        }
        boolean en=UiLanguage.english();
        LinearLayout box=new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(24*a.getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad,pad,pad);
        TextView text=new TextView(a);
        RecorderStyle.text(text,RecorderStyle.BODY);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(text);
        box.addView(bar);
        AlertDialog dialog=new RecorderDialogBuilder(a).transfer().setTitle(job.reverse?(en?"USB → HU":"USB → ГУ"):(en?"HU → USB":"ГУ → USB")).setView(box)
                .setNeutralButton(en?"Stop":"Остановить",(d,i)->job.cancelled=true)
                .setPositiveButton(en?"Hide":"Скрыть",null).show();
        new Runnable(){
            public void run(){
                if (!dialog.isShowing() || a.isFinishing() || a.isDestroyed()) return;
                String result=job.result;
                bar.setIndeterminate(job.total==0 && result==null);
                bar.setProgress(job.percent);
                text.setText(result==null?job.details():result);
                if(result==null) bar.postDelayed(this,250);
                else {
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.GONE);
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(show("Закрыть"));
                }
            }
        }.run();
    }

    private static void selectExport(Activity a,SavedClip clip) {
        Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("video/mp4").putExtra(Intent.EXTRA_TITLE,clip.name);
        try {
            prefs(a).edit().putString("export",clip.source).apply();
            a.startActivityForResult(create,RecorderDialogs.EXPORT);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a,show("На ГУ отсутствует системный выбор файла"),Toast.LENGTH_LONG).show();
        }
    }
}
