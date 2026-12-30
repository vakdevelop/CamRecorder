package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.nio.file.Files;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** The queue on disk survives reboots. Only a live dialog can defer the historical clips. */
final class IncidentRequest {
    static final int DEFAULT=30;
    static final int[] PERIODS={15,30,60,120,180,360,720,1440};
    static final DateTimeFormatter FOLDER=DateTimeFormatter.ofPattern("dd.MM.uuuu_HH-mm-ss",Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Map<LocalDateTime,IncidentRequest> live=new ConcurrentHashMap<>();
    final LocalDateTime at;
    private File file;
    private int minutes=DEFAULT;
    volatile boolean choosing,waitingForCut;
    String priority;
    boolean priorityOnUsb;
    private boolean cancelled;

    boolean includes(String name) {
        // Clip names lose milliseconds. Exclude the next segment even if its
        // timestamp rounded down to the same second as the button press.
        return priority==null || ClipNames.ORDER.compare(name,priority)<=0;
    }

    private IncidentRequest(LocalDateTime at,boolean choosing) {
        this.at=at;
        this.choosing=choosing;
    }
    static IncidentRequest begin(LocalDateTime at,boolean choosing) {
        return live.computeIfAbsent(at,t->new IncidentRequest(t,choosing));
    }
    static IncidentRequest lookup(LocalDateTime at) { return live.get(at); }
    void release() { live.remove(at,this); }

    synchronized boolean enqueue(File dir,boolean local,boolean cutting) throws IOException {
        if(cancelled) { release(); return false; }
        waitingForCut=cutting;
        file=VideoArchive.queue(dir,at,local,minutes);
        return true;
    }

    // Serialized with archive work. Until confirmation only the request can exist.
    synchronized void cancel() throws IOException {
        if(!choosing) return;
        if(file!=null) {
            Files.deleteIfExists(file.toPath());
            release();
        }
        cancelled=true;
        choosing=false;
    }

    // Called on the same serial executor as archive copies, never from the UI thread.
    synchronized void confirm(int period) throws IOException {
        if (!choosing) return;
        try {
            if (file!=null && period!=minutes) {
                File next=new File(file.getParentFile(),file.getName().replace(".m"+minutes+".",".m"+period+"."));
                Files.move(file.toPath(),next.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                file=next;
            }
            minutes=period;
        } finally { choosing=false; }
    }

    void closed(String name,boolean onUsb) {
        priority=name;
        priorityOnUsb=onUsb;
        waitingForCut=false;
    }

    static int minutes(File job) {
        String name=job.getName();
        return name.startsWith(".m",28)?Integer.parseInt(name.substring(30,name.indexOf('.',30))):0;
    }
    static LocalDateTime since(File job,LocalDateTime at) {
        int n=minutes(job);
        if(n==0) return at.toLocalDate().minusDays(1).atStartOfDay(); // pre-upgrade request
        // Reserving all 24 hours while the picker is open can block the next segment
        // on a full drive. Protect the default until the user confirms a different window.
        return at.minusMinutes(n);
    }
}
