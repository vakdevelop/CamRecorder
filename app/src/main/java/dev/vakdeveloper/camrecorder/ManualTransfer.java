package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.time.LocalDateTime;
import java.util.*;

final class ManualTransfer {
    interface Volume {
        File open() throws IOException; // null when absent
        boolean present();
        void pause(long ms);
    }
    final boolean reverse;
    final String only;
    private Map<File,long[]> selected;
    ManualTransfer restrictTo(Map<File,long[]> selection) {
        selected=new HashMap<>(selection);
        return this;
    }
    volatile boolean cancelled;
    volatile String stage="Ожидание фоновой операции",result,current="";
    volatile int total,done,failed,percent,attempts;
    volatile long bytes,completed,active,start,elapsed,lastProgress,skipped;
    private String lastError="";
    ManualTransfer(boolean reverse,String only) { this.reverse=reverse; this.only=only; }

    private File await(Volume v) throws IOException {
        while (!cancelled) {
            File path=v.open();
            if (path!=null) return path;
            stage="Ожидание подключения исходной флешки";
            v.pause(1200);
        }
        throw new InterruptedIOException();
    }

    private File initial(Volume v) throws IOException {
        for(int n=1;;n++) {
            stage="Открытие USB · "+n+"/4";
            try { return await(v); }
            catch(IOException e) {
                if(cancelled || n==4) throw e;
                v.pause(1000L<<(n-1));
            }
        }
    }

    String run(File local,File samples,Volume v) throws IOException {
        stage="Подсчёт роликов";
        List<File> files;
        if(reverse) {
            File dir=initial(v);
            files=VideoArchive.snapshot(dir);
            if(only!=null) files.removeIf(f->!only.equals(f.getName()));
            if(!samples.isDirectory() && !samples.mkdirs() && !samples.isDirectory())
                throw new IOException("Нет доступа к памяти ГУ");
        } else files=VideoArchive.snapshot(local,samples);
        if(selected!=null) {
            files.removeIf(file->!selected.containsKey(file));
            if(files.size()!=selected.size()) throw new IOException("Выбранные записи недоступны. Обновите архив.");
            for(File file:files) checkSelection(file);
        }
        long[] sizes=new long[files.size()];
        for(int i=0;i<files.size();i++) bytes+=(sizes[i]=files.get(i).length());
        total=files.size();
        if(total==0) return "Нет доступных завершённых роликов";
        for(int i=0;i<total && !cancelled;i++) {
            File item=files.get(i);
            current=item.getName();
            long size=sizes[i];
            for(int n=1;!cancelled;) {
                attempts++;
                active=0;
                try {
                    stage="Подключение USB";
                    File path=await(v);
                    File source=reverse?new File(path,current):item;
                    File dest=reverse?samples:path;
                    checkSelection(source);
                    if(!source.isFile() || source.length()!=size || size==0)
                        throw new IOException("Файл изменён или недоступен");
                    if(reverse && !new File(dest,current).exists() && dest.getUsableSpace()<size+(512L<<20))
                        throw new IOException("Недостаточно места в ГУ");
                    String suffix=" · "+n+"/4";
                    stage="Копирование"+suffix;
                    VideoArchive archive=VideoArchive.forDestination(source.getParentFile(),
                        new ArchiveDirectory.Direct(dest,true),7,LocalDateTime.now(),s->{}).yieldToManual(()->cancelled);
                    start=lastProgress=System.nanoTime();
                    try {
                        archive.moveOne(source,(d,t,b,e)->{
                            if(cancelled) throw new java.util.concurrent.CancellationException();
                            lastProgress=System.nanoTime();
                            active=b;
                            if(b==size) stage="Завершение копирования"+suffix;
                            else if(b>size && !stage.startsWith("Проверка")) stage="Проверка SHA-256"+suffix;
                            updatePercent();
                        },()->!cancelled && v.present());
                        elapsed+=System.nanoTime()-start;
                    } finally {
                        start=0;
                    }
                    completed+=2*size;
                    active=0;
                    done++;
                    updatePercent();
                    break;
                } catch(IOException | RuntimeException error) {
                    active=0;
                    updatePercent();
                    if(cancelled) break;
                    lastError=current+" · "+error;
                    if(!v.present()) {
                        stage="Ожидание подключения исходной флешки";
                        v.pause(1200);
                        continue;
                    }
                    if(n==4) { failed++; skipped+=size; break; }
                    stage="Повтор "+(n+1)+"/4 · "+error.getMessage();
                    v.pause(1000L<<(n++-1));
                }
            }
        }
        current="";
        stage=cancelled?"Остановлено":"Завершено";
        return stage+" · перенесено "+done+" из "+total+" · осталось "+(total-done)+
                " · ошибок "+failed+(failed>0?"\n"+lastError:"");
    }

    private void checkSelection(File file) throws IOException {
        if(selected==null) return;
        long[] expected=selected.get(file);
        if(expected==null || file.length()!=expected[0] || file.lastModified()!=expected[1])
            throw new IOException("Выбранная запись изменилась");
    }

    private void updatePercent() {
        percent=done==total?100:(int)Math.min(99,100*(completed+active)/Math.max(1,2*bytes));
    }

    String estimate(long now) {
        if(start==0) return "";
        if(now-lastProgress>=3_000_000_000L) return "\nОжидание накопителя…";
        // One sample includes the complete write, sync, reopen and verification.
        long copied=completed/2, nanos=elapsed;
        if(copied==0 || nanos<=0) return "\nОценка после первого ролика";
        double rate=copied*1e9/nanos;
        long left=Math.max(0,bytes-skipped-copied-active/2);
        long seconds=Math.max(1,(long)Math.ceil(left/rate));
        return String.format(Locale.ROOT,"\nВ среднем %.1f МиБ/с · осталось ≈ %d:%02d",
                rate/1048576,seconds/60,seconds%60);
    }

    String details() {
        return stage+(total==0?"":String.format(Locale.ROOT,"\n%d из %d · %.1f МиБ · %d%% · ошибок %d",
            done,total,bytes/1048576.0,percent,failed))+"\n"+current+estimate(System.nanoTime());
    }
}
