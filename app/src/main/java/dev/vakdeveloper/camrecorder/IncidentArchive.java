package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Only direct recorder clips in dated incident directories are managed here. */
final class IncidentArchive {
    final File records;
    final String volume;
    final LocalDateTime at;
    private final File folder;
    final String name;
    final boolean legacy;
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

    private IncidentArchive(File records,String volume,File folder,LocalDateTime at) {
        this.records=records;
        this.volume=volume;
        this.folder=folder;
        this.name=folder.getName();
        this.at=at;
        legacy=name.startsWith("Incident_");
    }

    static List<IncidentArchive> scan(File records,String volume) throws IOException {
        List<IncidentArchive> result=new ArrayList<>();
        if (!directory(records)) throw new IOException("USB");
        scanFolders(result,records,records,volume);
        File nested=new File(records,"Incidents");
        if(!records.getName().equals("incidents") && directory(nested)) scanFolders(result,records,nested,volume);
        result.sort(Comparator.comparing((IncidentArchive a)->a.at).reversed());
        return result;
    }

    private static void scanFolders(List<IncidentArchive> result,File records,File root,String volume) throws IOException {
        File[] items=root.listFiles();
        if(items==null) throw new IOException("USB");
        for(File dir:items) {
            String name=dir.getName();
            if(!directory(dir)) continue;
            LocalDateTime at;
            try {
                if(name.matches("Incident_[0-9]{4}-[0-9]{2}-[0-9]{2}") && root.equals(records))
                    at=LocalDate.parse(name.substring(9)).atStartOfDay();
                else if(!root.equals(records) || root.getName().equals("incidents"))
                    at=LocalDateTime.parse(name,IncidentRequest.FOLDER);
                else continue;
            } catch(DateTimeException invalid) { continue; }
            IncidentArchive day=new IncidentArchive(records,volume,dir,at);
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
    }

    private static boolean directory(File f) {
        return Files.isDirectory(f.toPath(),LinkOption.NOFOLLOW_LINKS);
    }


    IncidentArchive only(Clip clip) {
        if(!clips.contains(clip)) throw new IllegalArgumentException("Clip outside incident");
        IncidentArchive selected=new IncidentArchive(records,volume,folder,at);
        selected.clips.add(clip);
        selected.bytes=clip.size;
        return selected;
    }

    boolean valid(Clip clip) {
        File f=clip.file;
        return directory(records) && directory(folder.getParentFile()) && directory(folder) && folder.equals(f.getParentFile())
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
        File dir=folder;
        if(directory(dir)) {
            String[] remaining=dir.list();
            if(remaining!=null && remaining.length==0) dir.delete();
        }
        return count;
    }
}
