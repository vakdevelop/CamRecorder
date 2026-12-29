package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;

/** USB archive and local retention for closed clips. */
final class VideoArchive {
    static final int DEFAULT_DAYS = 7;
    private static final Object LOCAL_FILES = new Object();
    private static final Set<String> USB_ACTIVE = new HashSet<>();
    private static final Set<File> COPYING = new HashSet<>();
    private static final long MARGIN = 32L << 20;
    private static final String PREFIX = ClipNames.LEGACY;
    static final Pattern FINISHED = ClipNames.FINISHED;
    static final Pattern PARTIAL = Pattern.compile(PREFIX + "\\.partial\\.mp4");
    static final Pattern SAVE_MARKER = Pattern.compile(PREFIX + "\\.partial\\.mp4\\.keep");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("uuuuMMdd_HHmmss_SSS", Locale.US)
            .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static final Pattern JOB = Pattern.compile("incident_[0-9]{8}_[0-9]{6}_[0-9]{3}(?:\\.m(?:15|30|60|120|180|360|720|1440))?(?:\\.hu)?\\.request");
    private final File internal;
    private final ArchiveDirectory usb;
    private final int days;
    private final LocalDateTime now;
    private final Progress progress;
    private final byte[] buffer = new byte[256 * 1024];

    private java.util.function.BooleanSupplier manualPending=()->false;
    VideoArchive yieldToManual(java.util.function.BooleanSupplier pending) {
        manualPending=pending;
        return this;
    }

    interface Progress {
        default void beforeTransfer(VideoArchive archive,ArchiveDirectory destination) { }
        void show(String message);
        default void incident(String message,boolean done) { show(message); }
        default void saved(boolean local,int count,String folder) {
            incident("Происшествие · "+(local?"ГУ · ":"USB · ")+folder+" · файлов "+count,true);
        }
    }
    static boolean hasIncident(File dir) {
        String[] jobs=dir.list((d,n)->JOB.matcher(n).matches());
        return jobs!=null && jobs.length!=0;
    }

    VideoArchive(File internal, File usb, int days, LocalDateTime now, Progress progress) {
        this(internal, usb == null ? null : new ArchiveDirectory.Direct(usb), days, now, progress);
    }

    static VideoArchive forDestination(File internal, ArchiveDirectory usb, int days, LocalDateTime now, Progress progress) {
        return new VideoArchive(internal, usb, days, now, progress);
    }

    private VideoArchive(File internal, ArchiveDirectory usb, int days, LocalDateTime now, Progress progress) {
        this.internal = internal;
        this.usb = usb;
        this.days = Math.max(1, days);
        this.now = now;
        this.progress = progress;
    }

    static void request(File dir, LocalDateTime at) throws IOException {
        request(dir,at,false);
    }

    static File incidents(File internal) { return new File(internal.getParentFile(),"incidents"); }

    static void request(File dir,LocalDateTime at,boolean local) throws IOException {
        queue(dir,at,local,0);
    }

    static File queue(File dir,LocalDateTime at,boolean local,int minutes) throws IOException {
        ensureDir(dir);
        File job = new File(dir, "incident_" + STAMP.format(at) + (minutes==0?"":".m"+minutes) + (local?".hu.request":".request"));
        synchronized (LOCAL_FILES) {
            if (!job.createNewFile() && !job.isFile()) throw new IOException("Не удалось сохранить запрос");
            return job;
        }
    }

    static boolean pending(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File file : files)
            if (JOB.matcher(file.getName()).matches() || FINISHED.matcher(file.getName()).matches()) return true;
        return false;
    }

    static LocalDateTime started(File file) {
        return started(file.getName());
    }

    static LocalDateTime started(String name) {
        if (ClipNames.current(name)) return ClipNames.start(name);
        return LocalDateTime.parse(name.substring(4,23), STAMP);
    }

    // Only inspect MP4 metadata for a clip straddling a cutoff. A normal segment
    // is at most five minutes plus keyframe delay. Keep uncertain boundary clips.
    static java.util.function.ToLongFunction<File> duration = file -> 0;
    private static boolean endsAfter(ArchiveDirectory.Entry entry, LocalDateTime cutoff) {
        String name=entry.name();
        LocalDateTime start=started(name);
        if (!ClipNames.current(name)) {
            Matcher m=FINISHED.matcher(name);
            if (!m.matches()) throw new IllegalArgumentException(name);
            return start.plus(Duration.ofMillis(Long.parseLong(m.group(1)))).isAfter(cutoff);
        }
        if (!start.isBefore(cutoff)) return true;
        if (!start.plusMinutes(6).isAfter(cutoff)) return false;
        if (!(entry instanceof ArchiveDirectory.DirectEntry)) return true;
        long ms=duration.applyAsLong(((ArchiveDirectory.DirectEntry)entry).file);
        return ms<=0 || start.plus(Duration.ofMillis(ms+999)).isAfter(cutoff);
    }

    private static void ensureDir(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
            throw new IOException("Недоступен каталог " + dir);
    }

    private static File[] list(File dir) throws IOException {
        File[] entries = dir.listFiles();
        if (entries == null) throw new IOException("Нет доступа к " + dir);
        Arrays.sort(entries, Comparator.comparing(File::getName));
        return entries;
    }

    static List<File> clips(File[] entries) {
        List<File> result = new ArrayList<>();
        for (File f : entries) {
            if (!FINISHED.matcher(f.getName()).matches() || !f.isFile() || Files.isSymbolicLink(f.toPath())) continue;
            try { started(f); result.add(f); } catch (DateTimeException ignored) { }
        }
        result.sort(Comparator.comparing(File::getName,ClipNames.ORDER));
        return result;
    }

    private static boolean eligible(ArchiveDirectory.Entry entry, LocalDateTime since, LocalDateTime at) {
        return !started(entry.name()).isAfter(at) && endsAfter(entry,since);
    }

    static List<ArchiveDirectory.Entry> archivedClips(ArchiveDirectory dir) throws IOException {
        List<ArchiveDirectory.Entry> result = new ArrayList<>();
        for (ArchiveDirectory.Entry entry : dir.files()) {
            if (!FINISHED.matcher(entry.name()).matches()) continue;
            try { started(entry.name()); result.add(entry); } catch (DateTimeException ignored) { }
        }
        result.sort(Comparator.comparing(ArchiveDirectory.Entry::name,ClipNames.ORDER));
        return result;
    }

    private static LocalDateTime incidentTime(File job) {
        return LocalDateTime.parse(job.getName().substring(9,28), STAMP);
    }

    static boolean isUsbActive(String name) {
        synchronized (USB_ACTIVE) { return USB_ACTIVE.contains(name); }
    }

    static void usbActive(String name, boolean active) {
        synchronized (USB_ACTIVE) {
            if (active) USB_ACTIVE.add(name);
            else USB_ACTIVE.remove(name);
        }
    }

    private static boolean usbPending(LocalDateTime since, LocalDateTime at) {
        synchronized (USB_ACTIVE) {
            for (String name : USB_ACTIVE) {
                LocalDateTime start = started(name);
                if (!start.isAfter(at) && start.isAfter(since.minusMinutes(10))) return true;
            }
        }
        return false;
    }

    private void incident(File job, File[] local, List<ArchiveDirectory.Entry> dispensable) throws IOException {
        boolean hu=job.getName().endsWith(".hu.request");
        LocalDateTime at = incidentTime(job);
        boolean legacy=IncidentRequest.minutes(job)==0;
        IncidentRequest request=IncidentRequest.lookup(at);
        if(request!=null && request.waitingForCut) {
            progress.incident("Происшествие · ждём завершения ролика",false);
            return;
        }
        boolean choosing=request!=null && request.choosing;
        if(choosing && (request.copied!=null || request.priority==null)) return;
        LocalDateTime since = IncidentRequest.since(job,at);
        // A cut may still be waiting for the next keyframe. The close schedules another pass.
        boolean identified=request!=null && request.priority!=null;
        if(!identified) for (File f : local) {
            if (PARTIAL.matcher(f.getName()).matches() && !started(f).isAfter(at)
                    && started(f).isAfter(since.minusMinutes(10))) {
                progress.incident("Происшествие · ждём завершения ролика",false);
                return;
            }
        }
        if (!identified && usbPending(since,at)) {
            progress.incident("Происшествие · ждём завершения ролика",false);
            return;
        }
        String folderName = legacy?"Incident_"+at.toLocalDate():IncidentRequest.FOLDER.format(at);
        List<ArchiveDirectory.Entry> selected = new ArrayList<>();
        ArchiveDirectory.Entry priority=null;
        boolean onlyCurrent=choosing && identified;
        if(!hu) for (ArchiveDirectory.Entry entry : archivedClips(usb)) {
            if(request!=null && request.priorityOnUsb && entry.name().equals(request.priority)) priority=entry;
            else if (!onlyCurrent && (!identified || request.includes(entry.name())) && eligible(entry,since,at)) selected.add(entry);
        }
        List<File> sources=clips(list(internal));
        File samples=new File(internal.getParentFile(),"samples");
        if(hu && samples.isDirectory() && !Files.isSymbolicLink(samples.toPath())) sources.addAll(clips(list(samples)));
        for (File file : sources) {
            ArchiveDirectory.Entry entry=new ArchiveDirectory.DirectEntry(file);
            if(request!=null && !request.priorityOnUsb && entry.name().equals(request.priority)) priority=entry;
            else if (!onlyCurrent && (!identified || request.includes(entry.name())) && eligible(entry,since,at)) selected.add(entry);
        }
        selected.sort(Comparator.comparing(ArchiveDirectory.Entry::name,ClipNames.ORDER.reversed()));
        if(priority!=null) selected.add(0,priority);
        else if(identified)
            throw new IOException("Не найден текущий ролик · "+request.priority);
        Set<String> saved=new HashSet<>();
        if (!selected.isEmpty()) {
            ArchiveDirectory dest=usb;
            if(hu) {
                File root=incidents(internal);
                ensureDir(root);
                dest=new ArchiveDirectory.Direct(root,true);
            }
            if(!hu && !legacy) dest=dest.directory("Incidents");
            ArchiveDirectory folder = dest.directory(folderName);
            int index = 0;
            for (ArchiveDirectory.Entry entry : selected) {
                progress.incident("Происшествие · " + (++index) + " из " + selected.size(),false);
                if(entry==priority && request.copied!=null) {
                    ArchiveDirectory.Entry checked=folder.find(request.copied);
                    if(checked!=null && checked.size()==request.copiedBytes && checked.size()==entry.size()) {
                        saved.add(request.copied);
                        continue;
                    }
                }
                String target=destinationName(entry,folder);
                if (hu) preserveLocal((ArchiveDirectory.DirectEntry)entry,(ArchiveDirectory.Direct)folder,target);
                else {
                    makeRoom(entry, folder, dispensable,target);
                    copy(entry, folder,target);
                }
                saved.add(target);
                if(entry==priority) {
                    request.copied=target;
                    request.copiedBytes=entry.size();
                }
            }
        }
        if(choosing) {
            if(!saved.isEmpty()) progress.incident("Происшествие · ролик сохранён",false);
            return;
        }
        if (!job.delete()) throw new IOException("Не удалось завершить запрос");
        if(request!=null) request.release();
        if(selected.isEmpty()) progress.incident("Происшествие · нет записей за выбранный период",true);
        else progress.saved(hu,saved.size(),folderName);
    }

    void saveSelected(ArchiveDirectory.Entry source,boolean local) throws IOException {
        if(!FINISHED.matcher(source.name()).matches() || isUsbActive(source.name()) || source.size()<=0)
            throw new IOException("Ролик недоступен");
        // Manual archiving has no button-press event. Use the recording's own timestamp.
        String folderName=IncidentRequest.FOLDER.format(started(source.name()));
        if(local) {
            File root=incidents(internal);
            ensureDir(root);
            ArchiveDirectory.Direct dir=(ArchiveDirectory.Direct)new ArchiveDirectory.Direct(root,true).directory(folderName);
            preserveLocal((ArchiveDirectory.DirectEntry)source,dir,destinationName(source,dir));
        } else {
            ArchiveDirectory dir=usb.directory("Incidents").directory(folderName);
            copy(source,dir,destinationName(source,dir),()->{});
        }
    }

    // A second directory entry survives unlinking the ordinary clip and costs
    // no additional video space. Only closed immutable clips are linked.
    private void preserveLocal(ArchiveDirectory.DirectEntry source,ArchiveDirectory.Direct dir,
                               String name) throws IOException {
        File target=new File(dir.path(),name);
        if (dir.find(name)==null) {
            try {
                Files.createLink(target.toPath(),source.file.toPath());
                return;
            } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
                if (dir.freeBytes()<source.size()+(512L<<20)) throw new IOException("Мало места в ГУ для происшествия",unavailable);
                ArchiveDirectory.Entry temp=dir.find(dir.temporaryName(name));
                if(temp!=null && !temp.delete()) throw new IOException("Не удалось повторить копирование в ГУ");
            }
        } else if (Files.isSameFile(target.toPath(),source.file.toPath())) return;
        copy(source,dir,name);
    }

    private static boolean protectedClip(File f) {
        return f.getName().endsWith("-save.mp4");
    }

    static boolean hasLocalRequest(File dir) {
        String[] names=dir.list((d,n)->n.endsWith(".hu.request") && JOB.matcher(n).matches());
        return names!=null && names.length!=0;
    }

    boolean saveLocalIncidents() throws IOException {
        if(!internal.isDirectory()) return true;
        File[] files=list(internal);
        for(int i=files.length-1;i>=0;i--) {
            File job=files[i];
            if(!JOB.matcher(job.getName()).matches() || !job.getName().endsWith(".hu.request")) continue;
            incident(job,files,Collections.emptyList());
            if(job.exists()) return false;
        }
        return true;
    }

    void run() throws IOException {
        ensureDir(internal);
        if(hasLocalRequest(internal) && !saveLocalIncidents()) return;
        File[] local = list(internal);
        List<File> queued = clips(local);
        boolean hasJob = false;
        for(File f:local) if(JOB.matcher(f.getName()).matches()) {
            if(f.getName().endsWith(".hu.request")) return; // queued during this pass
            hasJob=true;
        }
        if (usb == null) {
            progress.show("Ожидание USB · в ГУ " + queued.size());
            if (hasJob) progress.incident("Ожидание USB для сохранения происшествия",false);
            return;
        }
        List<ArchiveDirectory.Entry> archived = archivedClips(usb);
        if (hasJob) {
            // Any pending event window and all more recent recordings must survive
            // space reclamation until their independent copies have been verified.
            LocalDateTime earliest = now;
            for (File job : local) {
                if (!JOB.matcher(job.getName()).matches() || job.getName().endsWith(".hu.request")) continue;
                LocalDateTime first = IncidentRequest.since(job,incidentTime(job));
                if (first.isBefore(earliest)) earliest = first;
            }
            List<ArchiveDirectory.Entry> dispensable = new ArrayList<>();
            for (ArchiveDirectory.Entry entry : archived)
                if (!endsAfter(entry,earliest)) dispensable.add(entry);
            Set<ArchiveDirectory.Entry> removedForIncident = new HashSet<>(dispensable);
            // A recent incident must not wait behind a previous unfinished request.
            for (int i=local.length-1;i>=0;i--) {
                File job=local[i];
                if (!JOB.matcher(job.getName()).matches() || job.getName().endsWith(".hu.request")) continue;
                incident(job, local, dispensable);
                if (job.exists()) return;
            }
            removedForIncident.removeAll(dispensable);
            archived.removeAll(removedForIncident);
        }
        LocalDateTime cutoff = now.minusDays(days);
        Iterator<ArchiveDirectory.Entry> entries = archived.iterator();
        while (entries.hasNext()) {
            ArchiveDirectory.Entry entry = entries.next();
            if (entry.name().endsWith("-save.mp4") || endsAfter(entry,cutoff)) continue;
            if (manualPending.getAsBoolean() || hasRequest()) return;
            if (!entry.delete()) throw new IOException("USB · не удалось удалить старый ролик");
            entries.remove();
        }
        if (!manualPending.getAsBoolean() && !hasRequest()) progress.beforeTransfer(this,usb);
        int moved = 0;
        for (File file : queued) {
            if (manualPending.getAsBoolean() || hasRequest()) return;
            if (!hasJob) progress.show("На USB · " + (moved + 1) + " из " + queued.size());
            if (move(file, archived)) moved++;
        }
        progress.show(moved == 0 ? "USB подключён" : "На USB перенесено · " + moved);
    }

    interface BatchProgress { void update(int done,int total,long bytes,long expected); }
    private BatchProgress batch;
    private long processed,expected;
    private int done,total;

    static int clearLocal(File internal,File samples,List<File> selected) {
        int deleted=0;
        synchronized (LOCAL_FILES) {
            if (hasIncident(internal)) return 0;
            for (File clip:selected) {
                File parent=clip.getParentFile();
                if ((!internal.equals(parent) && !samples.equals(parent)) ||
                        !FINISHED.matcher(clip.getName()).matches() || COPYING.contains(clip) ||
                        Files.isSymbolicLink(parent.toPath()) || Files.isSymbolicLink(clip.toPath()) ||
                        !clip.isFile()) continue;
                if (clip.delete()) deleted++;
            }
        }
        return deleted;
    }

    static List<File> snapshot(File... dirs) throws IOException {
        List<File> files=new ArrayList<>();
        for (File dir:dirs) if (dir.exists()) files.addAll(clips(list(dir)));
        return files;
    }

    void moveOne(File file,BatchProgress listener,java.util.function.BooleanSupplier valid) throws IOException {
        batch=listener;
        expected=2*file.length();
        processed=0;
        try {
            if (Files.isSymbolicLink(file.toPath()) || !move(file,Collections.emptyList(),valid))
                throw new IOException("Исходный файл недоступен");
        } finally { batch=null; }
    }

    int moveAll(File samples,BatchProgress listener) throws IOException {
        if (usb==null || !usb.mounted()) throw new IOException("Подключите флешку");
        List<File> files=new ArrayList<>();
        for (File dir:Arrays.asList(internal,samples))
            if (dir.exists()) files.addAll(clips(list(dir)));
        total=files.size();
        processed=expected=done=0;
        for (File file:files) expected+=2L*file.length();
        batch=listener;
        try {
            listener.update(0,total,0,expected);
            for (File file:files) {
                if (!usb.mounted()) throw new IOException("Флешка отключена");
                if (Files.isSymbolicLink(file.toPath()) || !move(file,Collections.emptyList()))
                    throw new IOException("Ролик уже перенесён или недоступен в ГУ");
                listener.update(++done,total,processed,expected);
            }
            return done;
        } finally { batch=null; }
    }

    void moveSelected(String name) throws IOException {
        if (usb==null || !usb.mounted()) throw new IOException("Подключите флешку");
        if (!FINISHED.matcher(name).matches()) throw new IOException("Некорректное имя ролика");
        File source=new File(internal,name);
        // Manual transfers must not reclaim space by deleting unrelated footage.
        if (Files.isSymbolicLink(source.toPath()) || !move(source,Collections.emptyList()))
            throw new IOException("Ролик уже перенесён или недоступен в ГУ");
    }

    static final class TransferStopped extends InterruptedIOException {}
    private boolean moving;
    private void checkTransfer() throws TransferStopped {
        if(moving && manualPending.getAsBoolean()) throw new TransferStopped();
    }

    private boolean move(File file, List<ArchiveDirectory.Entry> archived) throws IOException {
        return move(file,archived,()->true);
    }

    private boolean move(File file,List<ArchiveDirectory.Entry> archived,
                         java.util.function.BooleanSupplier valid) throws IOException {
        synchronized (LOCAL_FILES) {
            if (hasIncident(internal)) throw new IOException("Приоритет у происшествия");
            if (!file.isFile()) return false; // Local rotation already removed this clip.
            if (!COPYING.add(file)) throw new IOException("Ролик уже переносится");
        }
        moving=true;
        try {
            checkTransfer();
            ArchiveDirectory.Entry source = new ArchiveDirectory.DirectEntry(file);
            String target=destinationName(source,usb);
            checkTransfer();
            makeRoom(source, usb, archived,target);
            // Verify direct transfers while the file is still temporary. Cancellation
            // during SHA-256 must leave neither a visible copy nor a missing source.
            copy(source,usb,target,usb instanceof ArchiveDirectory.Direct ? ()->{} : null);
            synchronized (LOCAL_FILES) {
                checkTransfer();
                ArchiveDirectory.Entry verified=usb.find(target);
                if (!valid.getAsBoolean() || !usb.mounted() || verified==null || verified.size()!=file.length())
                    throw new IOException("Флешка отключена");
                // A new incident may need both archives. Its request stays queued.
                if (hasIncident(internal)) throw new IOException("Приоритет у происшествия");
                if (!file.delete()) throw new IOException("Копия проверена · не удалось удалить оригинал из ГУ");
            }
            return true;
        } finally {
            moving=false;
            synchronized (LOCAL_FILES) {
                COPYING.remove(file);
            }
        }
    }

    static void reserveUsb(File internal, ArchiveDirectory usb, long segmentBytes) throws IOException {
        long required = segmentBytes + MARGIN;
        long free = usb.freeBytes();
        if (free >= required) return;
        if (usb.totalBytes() < required) throw new IOException("Флешка слишком мала для ролика");
        synchronized (LOCAL_FILES) {
            List<File> incidents = new ArrayList<>();
            if (internal.isDirectory()) {
                for (File file : list(internal))
                    if (JOB.matcher(file.getName()).matches()) incidents.add(file);
            }
            List<ArchiveDirectory.Entry> remove = new ArrayList<>();
            for (ArchiveDirectory.Entry entry : archivedClips(usb)) {
                if (entry.name().endsWith("-save.mp4") || neededForIncident(entry,incidents)) continue;
                remove.add(entry);
                free += entry.size();
                if (free >= required) break;
            }
            if (free < required) throw new IOException("На USB мало места для ролика");
            for (ArchiveDirectory.Entry entry : remove)
                if (!entry.delete()) throw new IOException("Не удалось освободить место на USB");
        }
    }

    /** Reserve room for a segment using only closed, ordinary local clips. */
    static void reserveInternal(File dir, long limit, long needed, long freeMargin) throws IOException {
        enforceInternalLimit(dir, limit, needed, freeMargin, null);
    }

    static void enforceInternalLimit(File dir, long limit, long needed, long freeMargin, File keep) throws IOException {
        synchronized (LOCAL_FILES) {
            File[] entries = list(dir);
            List<File> completed = clips(entries);
            long used = 0;
            for (File file : completed) used += file.length();
            List<File> incidents = new ArrayList<>();
            for (File file : entries) {
                if (PARTIAL.matcher(file.getName()).matches() && !Files.isSymbolicLink(file.toPath())) {
                    used += file.length();
                }
                if (JOB.matcher(file.getName()).matches()) incidents.add(file);
            }
            long overLimit=used+needed-limit;
            long shortage=freeMargin+needed-dir.getUsableSpace();
            if(overLimit<=0 && shortage<=0) return;

            // Plan the whole deletion first. If a segment cannot fit, keep the footage.
            List<File> remove = new ArrayList<>();
            for (File file : completed) {
                if (file.equals(keep) || protectedClip(file) || COPYING.contains(file) || neededForIncident(new ArchiveDirectory.DirectEntry(file), incidents)) continue;
                remove.add(file);
                overLimit-=file.length();
                if(shortage>0 && !linkedFile.test(file)) shortage-=file.length();
                if (overLimit<=0 && shortage<=0) break;
            }
            if (overLimit>0 || shortage>0) throw new IOException(
                "Мало места в ГУ в пределах лимита. Подключите USB или увеличьте лимит.");
            for (File file : remove) {
                if (!file.delete()) throw new IOException("ГУ · не удалось удалить старый ролик");
            }
        }
    }

    static java.util.function.Predicate<File> linkedFile=f->false;

    private static boolean neededForIncident(ArchiveDirectory.Entry entry, List<File> incidents) {
        for (File job : incidents) {
            LocalDateTime at=incidentTime(job);
            if (eligible(entry, IncidentRequest.since(job,at), at)) return true;
        }
        return false;
    }

    private void makeRoom(ArchiveDirectory.Entry source, ArchiveDirectory dir,
                          List<ArchiveDirectory.Entry> oldestFirst,String targetName) throws IOException {
        if (dir.find(targetName) != null) return;
        ArchiveDirectory.Entry temp = dir.find(dir.temporaryName(targetName));
        if (temp != null && !temp.delete()) throw new IOException("USB · не удалось повторить перенос");
        long required = source.size() + MARGIN;
        long free = usb.freeBytes();
        if (free >= required) return;
        if (source.size() <= 0 || usb.totalBytes() < required)
            throw new IOException("USB недоступен или слишком мал");
        long reclaimable = 0;
        List<ArchiveDirectory.Entry> remove = new ArrayList<>();
        for (ArchiveDirectory.Entry old : oldestFirst) {
            if (old.name().endsWith("-save.mp4") || old.size() <= 0) continue;
            remove.add(old);
            reclaimable += old.size();
            if (free + reclaimable >= required) break;
        }
        if (free + reclaimable < required) throw new IOException("USB · освободите место для копии");
        for (ArchiveDirectory.Entry old : remove) {
            checkTransfer();
            if (dir == usb && hasRequest()) throw new IOException("Приоритет у происшествия");
            if (!old.delete()) throw new IOException("USB · не удалось освободить место");
            oldestFirst.remove(old);
        }
    }

    private boolean hasRequest() throws IOException {
        String[] names = internal.list((dir,name) -> JOB.matcher(name).matches());
        if (names == null) throw new IOException("Память ГУ недоступна");
        return names.length != 0;
    }

    interface BackupProgress {
        void show(int index,int total,boolean verifying);
    }

    private java.util.function.BooleanSupplier backupActive;

    private void checkBackup() throws InterruptedIOException {
        if (backupActive!=null && (!backupActive.getAsBoolean() || manualPending.getAsBoolean()))
            throw new InterruptedIOException("Incident backup interrupted");
    }

    // Never rotate USB footage to make space for a secondary copy.
    int backupIncidents(java.util.function.BooleanSupplier active,BackupProgress listener) throws IOException {
        File root=incidents(internal);
        if (usb==null || !root.exists()) return 0;
        return copyIncidents(IncidentArchive.scan(root,"local"),false,active,listener);
    }

    int copyIncident(IncidentArchive event,boolean toHu,java.util.function.BooleanSupplier active,
                     BackupProgress listener) throws IOException {
        if(toHu==event.records.equals(incidents(internal))) throw new IOException("Неверный источник");
        if(usb==null || !usb.mounted()) throw new IOException("USB");
        return copyIncidents(Collections.singletonList(event),toHu,active,listener);
    }

    private int copyIncidents(List<IncidentArchive> days,boolean toHu,java.util.function.BooleanSupplier active,
                              BackupProgress listener) throws IOException {
        int total=0, copied=0, index=0;
        for(IncidentArchive day:days) total+=day.clips.size();
        backupActive=active;
        try {
            for(IncidentArchive day:days) {
                checkBackup();
                if(!usb.mounted()) throw new IOException("USB");
                ArchiveDirectory base=toHu?new ArchiveDirectory.Direct(internal.getParentFile(),true).directory("incidents"):
                        (day.legacy?usb:usb.directory("Incidents"));
                ArchiveDirectory folder=base.directory(day.name);
                Map<LocalDateTime,List<ArchiveDirectory.Entry>> byTime=new HashMap<>();
                for(ArchiveDirectory.Entry saved:archivedClips(folder)) {
                    byTime.computeIfAbsent(started(saved.name()).withNano(0),k->new ArrayList<>()).add(saved);
                }
                for(IncidentArchive.Clip clip:day.clips) {
                    checkBackup();
                    if(hasRequest()) throw new InterruptedIOException("Приоритет у происшествия");
                    if(!usb.mounted() || !day.valid(clip) || clip.size<=0) throw new IOException(clip.file.getName());
                    ArchiveDirectory.Entry source=new ArchiveDirectory.DirectEntry(clip.file);
                    final int current=++index, count=total;
                    List<ArchiveDirectory.Entry> candidates=byTime.computeIfAbsent(
                            started(source.name()).withNano(0),k->new ArrayList<>());
                    if(!candidates.isEmpty()) {
                        listener.show(current,count,true);
                        if(alreadyCopied(source,candidates)) {
                            if(!day.valid(clip) || !usb.mounted()) throw new IOException("USB");
                            continue;
                        }
                    }
                    String name=source.name();
                    for(int suffix=2;folder.find(name)!=null;suffix++) {
                        name=ClipNames.name(started(source.name()),suffix,source.name().endsWith("-save.mp4"));
                    }
                    // Never reclaim other recordings for a protected copy.
                    ArchiveDirectory.Entry temp=folder.find(folder.temporaryName(name));
                    if(temp!=null && !temp.delete()) throw new IOException("Не удалось удалить временную копию");
                    if(folder.freeBytes()<source.size()+(toHu?(512L<<20):MARGIN))
                        throw new IOException(toHu?"Недостаточно места в ГУ":"Недостаточно места на USB");
                    listener.show(current,count,false);
                    copy(source,folder,name,()->listener.show(current,count,true));
                    ArchiveDirectory.Entry saved=folder.find(name);
                    if(saved==null || !day.valid(clip) || !usb.mounted()) throw new IOException("USB");
                    candidates.add(saved);
                    copied++;
                }
            }
            checkBackup();
            return copied;
        } finally { backupActive=null; }
    }

    // Used off the UI thread only for matching timestamps and sizes on both drives.
    void matchIncident(IncidentArchive local,List<IncidentArchive> drives,Set<IncidentArchive.Clip> matched,
                       java.util.function.BooleanSupplier active) throws IOException {
        Map<IncidentArchive.Clip,byte[]> hashes=new HashMap<>();
        for(IncidentArchive day:drives) {
            if(!day.name.equals(local.name)) continue;
            for(IncidentArchive.Clip remote:day.clips) {
                LocalDateTime time=started(remote.file.getName()).withNano(0);
                for(IncidentArchive.Clip clip:local.clips) {
                    if(clip.size!=remote.size || !time.equals(started(clip.file.getName()).withNano(0))) continue;
                    if(!hashes.containsKey(clip)) hashes.put(clip,incidentDigest(local,clip,active));
                    if(!hashes.containsKey(remote)) hashes.put(remote,incidentDigest(day,remote,active));
                    if(Arrays.equals(hashes.get(clip),hashes.get(remote))) {
                        matched.add(clip);
                        matched.add(remote);
                    }
                }
            }
        }
    }

    private byte[] incidentDigest(IncidentArchive day,IncidentArchive.Clip clip,
                          java.util.function.BooleanSupplier active) throws IOException {
        if(!day.valid(clip) || clip.size<=0) throw new IOException(clip.file.getName());
        backupActive=active;
        try {
            byte[] digest=read(new ArchiveDirectory.DirectEntry(clip.file),null);
            if(!day.valid(clip)) throw new IOException(clip.file.getName());
            return digest;
        } finally { backupActive=null; }
    }

    // Check every candidate for this second, even when an earlier suffix was deleted.
    private boolean alreadyCopied(ArchiveDirectory.Entry source,List<ArchiveDirectory.Entry> candidates) throws IOException {
        byte[] digest=null;
        for(ArchiveDirectory.Entry file:candidates) {
            if(file.size()!=source.size()) continue;
            if(digest==null) digest=read(source,null);
            if(Arrays.equals(digest,read(file,null))) return true;
        }
        return false;
    }

    private byte[] read(ArchiveDirectory.Entry file, OutputStream out) throws IOException {
        MessageDigest hash;
        try { hash = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        long length=file.size(),received=0;
        try (InputStream in = file.read()) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                checkTransfer();
                checkBackup();
                if (out != null) out.write(buffer, 0, n);
                received+=n;
                hash.update(buffer, 0, n);
                if (batch!=null) {
                    processed+=n;
                    batch.update(done,total,processed,expected);
                }
            }
        }
        if(received!=length || file.size()!=length) throw new IOException("USB · копия не прошла проверку");
        return hash.digest();
    }

    // HU and USB may independently produce different clips in the same second.
    // Reuse a verified copy on retry, otherwise choose a distinct destination.
    private String destinationName(ArchiveDirectory.Entry source,ArchiveDirectory dir) throws IOException {
        String name=source.name();
        if (!ClipNames.current(name)) return name;
        for (int i=ClipNames.index(name);;i++) {
            String dest=ClipNames.name(started(name),i,name.endsWith("-save.mp4"));
            ArchiveDirectory.Entry old=dir.find(dest);
            if (old==null) return dest;
            if (old instanceof ArchiveDirectory.DirectEntry && source instanceof ArchiveDirectory.DirectEntry &&
                    Files.isSameFile(((ArchiveDirectory.DirectEntry)old).file.toPath(),((ArchiveDirectory.DirectEntry)source).file.toPath())) return dest;
            if (old.size()==source.size()) {
                BatchProgress listener=batch;
                batch=null;
                try { if (Arrays.equals(read(source,null),read(old,null))) return dest; }
                finally { batch=listener; }
            }
        }
    }

    private void copy(ArchiveDirectory.Entry source, ArchiveDirectory dir,String name) throws IOException {
        copy(source,dir,name,null);
    }

    private void copy(ArchiveDirectory.Entry source, ArchiveDirectory dir,String name,Runnable verifying) throws IOException {
        long size = source.size();
        if (size <= 0) throw new IOException("Недоступен ролик " + name);
        ArchiveDirectory.Entry target = dir.find(name);
        if (target != null) {
            if (size != target.size() || !Arrays.equals(read(source, null), read(target, null)))
                throw new IOException("USB · уже есть другой файл с этим именем");
            return;
        }
        if (dir.freeBytes() < size + MARGIN) throw new IOException("На USB мало места · освободите место для копии");
        ArchiveDirectory.Entry temp = dir.create(dir.temporaryName(name), "video/mp4");
        boolean published = false;
        try {
            byte[] original;
            try (FileOutputStream out = temp.write()) {
                original = read(source, out);
                out.getFD().sync();
            }
            if (temp.size() != size || source.size()!=size)
                throw new IOException("USB · копия не прошла проверку");
            // A failed backup must not expose a corrupt file in the incident list.
            if (verifying!=null) {
                verifying.run();
                if(!Arrays.equals(original,read(temp,null)) || source.size()!=size)
                    throw new IOException("USB · копия не прошла проверку");
                checkBackup();
            }
            if (dir.find(name) != null) throw new IOException("USB · имя уже занято " + name);
            // Set only a newly created copy, never an existing file or a hard link.
            if(source instanceof ArchiveDirectory.DirectEntry && temp instanceof ArchiveDirectory.DirectEntry) {
                long modified=((ArchiveDirectory.DirectEntry)source).file.lastModified();
                if(modified>0) {
                    try { ((ArchiveDirectory.DirectEntry)temp).file.setLastModified(modified); }
                    catch(SecurityException ignored) { /* Some USB volumes restrict timestamp changes. */ }
                }
            }
            checkTransfer();
            ArchiveDirectory.Entry completed = temp.rename(name);
            published = true;
            ArchiveDirectory.Entry saved=dir.find(name);
            if (saved==null || completed.size()!=size || saved.size()!=size ||
                    (verifying==null && !Arrays.equals(original,read(saved,null))) || saved.size()!=size || source.size()!=size)
                throw new IOException("USB · не удалось подтвердить перенос");
        } finally {
            if (!published) {
                try { temp.delete(); } catch (IOException | RuntimeException ignored) { }
            }
        }
    }
}
