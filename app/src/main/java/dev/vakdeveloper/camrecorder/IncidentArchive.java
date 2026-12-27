package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Only direct recorder clips in dated incident directories are managed here. */
final class IncidentArchive {
    final File records;
    final String volume;
    final LocalDate date;
    final List<Clip> clips=new ArrayList<>();
    long bytes;

    static final class Clip {
        final File file;
        final long size,modified;
        Clip(File f) {
            file=f;
            size=f.length();
            modified=f.lastModified();
        }
    }

    private IncidentArchive(File records,String volume,LocalDate date) {
        this.records=records;
        this.volume=volume;
        this.date=date;
    }

    static List<IncidentArchive> scan(File records,String volume) throws IOException {
        List<IncidentArchive> result=new ArrayList<>();
        if (!directory(records)) throw new IOException("USB");
        File[] items=records.listFiles();
        if(items==null) throw new IOException("USB");
        for(File dir:items) {
            String name=dir.getName();
            if(!name.matches("Incident_[0-9]{4}-[0-9]{2}-[0-9]{2}") || !directory(dir)) continue;
            LocalDate date;
            try { date=LocalDate.parse(name.substring(9)); }
            catch(DateTimeException invalid) { continue; }
            IncidentArchive day=new IncidentArchive(records,volume,date);
            File[] files=dir.listFiles();
            if(files==null) throw new IOException("USB");
            for(File file:VideoArchive.clips(files)) {
                Clip clip=new Clip(file);
                day.clips.add(clip);
                day.bytes+=clip.size;
            }
            Collections.reverse(day.clips);
            if(!day.clips.isEmpty()) result.add(day);
        }
        result.sort(Comparator.comparing((IncidentArchive a)->a.date).reversed());
        return result;
    }

    private static boolean directory(File f) {
        return Files.isDirectory(f.toPath(),LinkOption.NOFOLLOW_LINKS);
    }

    private File folder() { return new File(records,"Incident_"+date); }

    boolean valid(Clip clip) {
        File f=clip.file;
        return directory(records) && directory(folder()) && folder().equals(f.getParentFile())
                && Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS)
                && f.length()==clip.size && f.lastModified()==clip.modified;
    }

    // Never recursively remove a folder. Preserve new clips and unrelated files.
    int deleteCopies() throws IOException {
        int count=0;
        for(Clip clip:clips) {
            if(!valid(clip) || !clip.file.delete()) throw new IOException(clip.file.getName());
            count++;
        }
        File dir=folder();
        if(directory(dir)) {
            String[] remaining=dir.list();
            if(remaining!=null && remaining.length==0) dir.delete();
        }
        return count;
    }
}
