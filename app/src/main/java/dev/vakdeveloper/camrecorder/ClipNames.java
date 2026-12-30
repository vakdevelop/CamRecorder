package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;

final class ClipNames {
    static final String LEGACY="cam_[0-9]{8}_[0-9]{6}_[0-9]{3}_[0-9a-f]{32}";
    private static final String CURRENT="CamRecorder_[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}_[0-9]{2}-[0-9]{2}-[0-9]{2}";
    static final Pattern FINISHED=Pattern.compile("(?:"+LEGACY+"_([0-9]{1,12})ms|"+CURRENT+"(?:-([2-9]|[1-9][0-9]{1,8}))?)(?:-save|-test)?\\.mp4");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.uuuu_HH-mm-ss",Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    static boolean diagnostic(String name){return name.endsWith("-test.mp4");}
    static boolean current(String name){ return name.startsWith("CamRecorder_"); }
    static LocalDateTime start(String name){
        return LocalDateTime.parse(name.substring(12,31),DATE);
    }
    static String name(LocalDateTime start,int index,boolean saved){
        return "CamRecorder_"+DATE.format(start)+(index==1?"":"-"+index)+(saved?"-save":"")+".mp4";
    }
    static int index(String name){
        Matcher m=FINISHED.matcher(name);
        return m.matches() && m.group(2)!=null ? Integer.parseInt(m.group(2)) : 1;
    }
    static final Comparator<String> ORDER=Comparator.comparing((String n)->VideoArchive.started(n))
            .thenComparingInt(ClipNames::index).thenComparing(Comparator.naturalOrder());

    static String free(String partial,boolean saved,ArchiveDirectory folder) throws IOException {
        return free(VideoArchive.started(partial),saved,folder);
    }
    static String free(LocalDateTime start,boolean saved,ArchiveDirectory folder) throws IOException {
        for(int i=1;;i++){
            String candidate=name(start,i,saved);
            if(folder.find(candidate)==null) return candidate;
        }
    }
}
