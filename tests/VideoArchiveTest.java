package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;

public final class VideoArchiveTest {
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-12-14T17:35:00");
    private static final String ID = "_2f7b9485cb104a768390abac057c6bc1";
    private static final byte[] PAYLOAD = new byte[700_000];

    private static File clip(File dir, String stamp) throws IOException {
        File file = new File(dir,"cam_" + stamp + "_000" + ID + "_300000ms.mp4");
        Files.write(file.toPath(), PAYLOAD);
        return file;
    }

    private static void archive(File gu, File usb, int days) throws IOException {
        new VideoArchive(gu,usb,days,NOW,System.out::println).run();
    }

    private static void check(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }

    private static void localRotation(Path root) throws IOException {
        File dir = Files.createDirectory(root.resolve("rotation")).toFile();
        File oldest = clip(dir,"20261211_090000");
        File second = clip(dir,"20261212_090000");
        File incident = clip(dir,"20261214_170000");
        File ordinary = clip(dir,"20261214_173501");
        File protectedFile = new File(dir,"cam_20261210_090000_000"+ID+"_60000ms-save.mp4");
        Files.write(protectedFile.toPath(),PAYLOAD);
        File partial = new File(dir,"cam_20261214_173650_000"+ID+".partial.mp4");
        Files.write(partial.toPath(),PAYLOAD);
        File unrelated = new File(dir,"unrelated.mp4");
        Files.write(unrelated.toPath(),PAYLOAD);
        VideoArchive.request(dir,NOW);
        long segment = PAYLOAD.length;
        VideoArchive.reserveInternal(dir,6*segment,segment,0);
        check(!oldest.exists() && second.exists(), "evict only the oldest before a new clip");
        VideoArchive.reserveInternal(dir,4*segment,segment,0);
        check(!second.exists() && !ordinary.exists(), "skip incident footage while evicting ordinary clips");
        check(incident.exists() && protectedFile.exists() && unrelated.exists() && partial.exists(),
            "preserve incident, protected, unrelated and partial files");

        File remaining = clip(dir,"20261214_173600");
        try {
            VideoArchive.reserveInternal(dir,3*segment,segment,0);
            throw new AssertionError("admitted a clip above quota");
        } catch (IOException expected) {
            check(remaining.exists(), "preserve ordinary footage when reclaiming it cannot make enough room");
        }
        File lowDisk = new File(dir.getAbsolutePath()) {
            @Override public long getUsableSpace() { return segment; }
        };
        VideoArchive.reserveInternal(lowDisk,8*segment,segment,segment);
        check(!remaining.exists() && incident.exists(), "rotation preserves filesystem free space");
    }

    private static void usbRotation(Path root) throws IOException {
        File dir = Files.createDirectory(root.resolve("usbRotation")).toFile();
        File internal = Files.createDirectory(root.resolve("usbJobs")).toFile();
        File oldest = clip(dir,"20261211_090000");
        File incident = clip(dir,"20261214_170000");
        File protectedFile = new File(dir,"cam_20261210_090000_000"+ID+"_60000ms-save.mp4");
        Files.write(protectedFile.toPath(),PAYLOAD);
        VideoArchive.request(internal,NOW);
        File limit = new File(dir.getAbsolutePath()) {
            @Override public long getUsableSpace() { return 32L << 20; }
        };
        ArchiveDirectory volume = new ArchiveDirectory.Direct(limit);
        VideoArchive.reserveUsb(internal,volume,PAYLOAD.length);
        check(!oldest.exists() && incident.exists() && protectedFile.exists(),
            "USB rotation removes only the oldest ordinary clip outside a pending incident");
        try {
            VideoArchive.reserveUsb(internal,volume,PAYLOAD.length);
            throw new AssertionError("admitted a USB clip without sufficient writable space");
        } catch (IOException expected) {
            check(incident.exists() && protectedFile.exists(),"no loss when USB is full");
        }
    }

    private static void selectedTransfer(Path root) throws Exception {
        File local=Files.createDirectory(root.resolve("samples")).toFile();
        File usb=Files.createDirectory(root.resolve("selected")).toFile();
        File chosen=clip(local,"20261214_122400");
        File keep=clip(local,"20261214_122500");
        File unrelated=clip(usb,"20261010_144400");
        File dest=new File(usb,chosen.getName());
        VideoArchive archive=new VideoArchive(local,usb,7,NOW,s -> {});
        Files.write(dest.toPath(),new byte[PAYLOAD.length]);
        try {
            archive.moveSelected(chosen.getName());
            throw new AssertionError("Must detect different content of same size");
        } catch (IOException expected) {
            check(chosen.isFile() && dest.isFile(),"conflict keeps both files");
        }
        Files.delete(dest.toPath());
        try {
            archive.moveSelected("../"+keep.getName());
            throw new AssertionError("Reject path");
        } catch (IOException expected) { }
        archive.moveSelected(chosen.getName());
        check(!chosen.exists() && Arrays.equals(PAYLOAD,Files.readAllBytes(dest.toPath())),"move one clip");
        check(keep.isFile() && unrelated.isFile(),"manual action must not rotate either archive");
        File full=new File(usb.getPath()) {
            @Override public long getUsableSpace() { return 0; }
        };
        try {
            new VideoArchive(local,full,7,NOW,s -> {}).moveSelected(keep.getName());
            throw new AssertionError("No space");
        } catch (IOException expected) {
            check(keep.isFile() && unrelated.isFile(),"no rotation on a full drive");
        }
        try {
            new VideoArchive(local,(File)null,7,NOW,s -> {}).moveSelected(keep.getName());
            throw new AssertionError("No USB");
        } catch (IOException expected) {
            check(keep.isFile(),"keep local file on disconnect");
        }
    }

    private static void batch(Path root) throws Exception {
        File local=Files.createDirectory(root.resolve("batch")).toFile();
        File samples=Files.createDirectory(root.resolve("batch-samples")).toFile();
        File usb=Files.createDirectory(root.resolve("batch-usb")).toFile();
        VideoArchive a=new VideoArchive(local,usb,7,NOW,s->{});
        File one=clip(local,"20261214_070000"),two=clip(samples,"20261214_080000");
        File partial=new File(local,"cam_20261214_070000_000"+ID+".partial.mp4");
        Files.write(partial.toPath(),PAYLOAD);
        long[] last={0,0};
        int count=a.moveAll(samples,(done,total,bytes,size)->{
            check(total==2 && bytes>=last[0] && bytes<=size,"batch progress");
            last[0]=bytes;last[1]=done;
        });
        check(count==2 && last[0]==4L*PAYLOAD.length && last[1]==2,"batch count");
        for(File f:new File[]{one,two})
            check(!f.exists() && Arrays.equals(PAYLOAD,Files.readAllBytes(new File(usb,f.getName()).toPath())),"batch copy");
        check(partial.exists(),"partial untouched");
        File original=clip(local,"20261214_090000");
        File target=new File(usb,original.getName());
        try {
            boolean[] mounted={true};
            File drive=new File(usb.getPath()){
                @Override public boolean isDirectory(){return mounted[0] && super.isDirectory();}
            };
            new VideoArchive(local,drive,7,NOW,s->{}).moveAll(samples,(d,t,b,s)->{if(b==s)mounted[0]=false;});
            throw new AssertionError("missing destination");
        } catch(IOException expected) {check(original.exists(),"unplug keeps source");}
        Files.write(target.toPath(),new byte[PAYLOAD.length]);
        try {
            a.moveAll(samples,(d,t,b,s)->{});
            throw new AssertionError("wrong hash");
        } catch(IOException expected) {check(original.exists(),"bad hash keeps source");}
    }

    private static void manual(Path root) throws Exception {
        File local=Files.createDirectory(root.resolve("manual")).toFile();
        File usb=Files.createDirectory(root.resolve("flash")).toFile();
        File samples=root.resolve("back").toFile();
        File one=clip(local,"20261214_080000"), two=clip(local,"20261214_090000");
        File conflict=new File(usb,one.getName());
        Files.write(conflict.toPath(),new byte[PAYLOAD.length]);
        ManualTransfer job=new ManualTransfer(false,null);
        class Disk implements ManualTransfer.Volume {
            int calls,waits;
            boolean connected;
            public File open() throws IOException {
                check(job.total==2,"count before USB");
                if(!connected) return null;
                if(++calls==1) throw new IOException("I/O");
                return usb;
            }
            public boolean present(){ return connected; }
            public void pause(long ms){ waits++; connected=true; }
        }
        Disk disk=new Disk();
        job.run(local,samples,disk);
        check(disk.waits==4 && job.failed==1 && job.done==1 && one.exists() && !two.exists(),"skip conflict");
        ManualTransfer back=new ManualTransfer(true,two.getName());
        back.run(local,samples,disk);
        check(back.done==1 && conflict.exists() && !new File(usb,two.getName()).exists() &&
                Arrays.equals(PAYLOAD,Files.readAllBytes(new File(samples,two.getName()).toPath())),"reverse");
        ManualTransfer retry=new ManualTransfer(false,null);
        check(one.delete() && conflict.delete(),"reset conflict fixture");
        File extra=clip(local,"20261214_093000");
        Disk unstable=new Disk(){
            boolean first=true;
            @Override public boolean present(){
                if(first){first=false;connected=false;}
                return connected;
            }
        };
        unstable.connected=true;
        unstable.calls=1;
        retry.run(local,samples,unstable);
        check(unstable.waits==1 && retry.done==2 && !extra.exists() &&
                !new File(samples,two.getName()).exists(),"remount before delete");
    }

    private static void selection(Path root) throws Exception {
        File base=Files.createDirectory(root.resolve("selection")).toFile();
        File hu=new File(base,"clips"), usb=new File(base,"Records"), samples=new File(base,"samples");
        check(hu.mkdir() && usb.mkdir(),"fixture");
        File keep=clip(hu,"20261214_100000"), selected=clip(hu,"20261214_100500");
        ManualTransfer.Volume disk=new ManualTransfer.Volume() {
            public File open(){return usb;}
            public boolean present(){return true;}
            public void pause(long ms){}
        };
        String folder="14.12.2026_10-05-00";
        check(selected.setLastModified(1700000000000L),"set source modification time");
        long modified=selected.lastModified();
        VideoArchive archive=new VideoArchive(hu,usb,7,NOW,s->{});
        archive.saveSelected(new ArchiveDirectory.DirectEntry(selected),true);
        ManualTransfer move=new ManualTransfer(false,null).restrictTo(Collections.singletonMap(selected,
                new long[]{selected.length(),selected.lastModified()}));
        move.run(hu,samples,disk);
        File moved=new File(usb,selected.getName());
        check(move.done==1 && keep.isFile() && !selected.exists() && moved.exists(),"only selected clip moved");
        archive.saveSelected(new ArchiveDirectory.DirectEntry(moved),false);
        check(IncidentArchive.scan(VideoArchive.incidents(hu),"hu").size()==1 &&
                IncidentArchive.scan(usb,"usb").size()==1 && moved.exists(),"both incident copies retained");
        File huCopy=new File(new File(VideoArchive.incidents(hu),folder),selected.getName());
        File usbCopy=new File(new File(usb,"Incidents/"+folder),selected.getName());
        check(huCopy.isFile() && usbCopy.isFile(),"manual incident uses recording start on both drives");
        check(huCopy.lastModified()==modified && moved.lastModified()==modified &&
                usbCopy.lastModified()==modified,"preserve original modification time");
        File other=Files.write(new File(usb,"CamRecorder_13.12.2026_23-59-59-2.mp4").toPath(),PAYLOAD).toFile();
        archive.saveSelected(new ArchiveDirectory.DirectEntry(other),false);
        check(new File(usb,"Incidents/13.12.2026_23-59-59/"+other.getName()).isFile(),
                "each selected clip keeps its own date across midnight");
        ManualTransfer stale=new ManualTransfer(true,null).restrictTo(Collections.singletonMap(moved,
                new long[]{moved.length()+1,moved.lastModified()}));
        try { stale.run(hu,samples,disk); throw new AssertionError("changed selection"); }
        catch(IOException expected){ check(moved.exists(),"changed clip kept"); }
    }

    private static void deleteDuringMove(Path root) throws Exception {
        File local=Files.createDirectory(root.resolve("cancelLocal")).toFile();
        File usb=Files.createDirectory(root.resolve("cancelUsb")).toFile();
        File samples=Files.createDirectory(root.resolve("cancelSamples")).toFile();
        File keep=clip(local,"20261214_090000");
        for(boolean verifying:new boolean[]{false,true}) {
            File file=clip(local,"20261214_100000");
            boolean[] stop={false};
            VideoArchive archive=new VideoArchive(local,usb,7,NOW,s->{}).yieldToManual(()->stop[0]);
            try {
                archive.moveOne(file,(d,t,bytes,expected)->{
                    if(bytes>(verifying?PAYLOAD.length:0)) stop[0]=true;
                },()->true);
                throw new AssertionError("movement did not yield");
            } catch(VideoArchive.TransferStopped expected) {}
            check(file.exists() && usb.list().length==0,"no partial or published copy after cancellation");
            check(VideoArchive.clearLocal(local,samples,Collections.singletonList(file))==1 &&
                    !file.exists() && keep.exists(),"delete only confirmed source after cleanup");
        }
        File temp=new File(usb,"."+keep.getName()+".copying");
        try {
            new VideoArchive(local,usb,7,NOW,s->{}).yieldToManual(temp::exists).run();
            throw new AssertionError("background copy did not yield");
        } catch(VideoArchive.TransferStopped expected) {}
        check(keep.exists() && usb.list().length==0,"automatic transfer cleans up");
        archive(local,usb,7);
        check(!keep.exists() && new File(usb,keep.getName()).isFile(),"remaining transfer can resume");
    }

    public static void main(String[] args) throws Exception {
        new Random(24).nextBytes(PAYLOAD);
        Path root = Files.createTempDirectory("h9-test-");
        deleteDuringMove(root);
        selectedTransfer(root);
        batch(root);
        manual(root);
        selection(root);
        File clipsDir=Files.createDirectory(root.resolve("clearLocal")).toFile();
        File samplesDir=Files.createDirectory(root.resolve("clearSamples")).toFile();
        File external=clip(root.toFile(),"20261214_080000");
        File normal=clip(clipsDir,"20261214_090000"), sample=clip(samplesDir,"20261214_100000");
        File saved=new File(clipsDir,normal.getName().replace(".mp4","-save.mp4"));
        Files.copy(normal.toPath(),saved.toPath());
        File active=new File(clipsDir,"cam_20261214_090000_000"+ID+".partial.mp4");
        Files.write(active.toPath(),PAYLOAD);
        File newer=clip(clipsDir,"20261214_110000");
        check(VideoArchive.clearLocal(clipsDir,samplesDir,Arrays.asList(normal,sample,saved,external,active))==3 &&
            !normal.exists() && !sample.exists() && !saved.exists() && active.exists() && external.exists() && newer.exists(),"clear only selected local clips");
        ManualTransfer eta=new ManualTransfer(false,null);
        eta.start=eta.lastProgress=1;
        eta.bytes=300L<<20;
        eta.completed=200L<<20;
        eta.elapsed=10_000_000_000L;
        check(eta.estimate(1).endsWith("0:20") && eta.estimate(2_000_000_000L).endsWith("0:20"),"stable estimate");
        check(eta.estimate(4_000_000_000L).contains("Ожидание"),"stall");
        eta.active=100L<<20;
        check(eta.estimate(1).endsWith("0:15"),"progress estimate");
        localRotation(root);
        usbRotation(root);
        File gu = Files.createDirectory(root.resolve("local")).toFile();
        File usb = Files.createDirectory(root.resolve("usb")).toFile();
        File incident = new File(usb,"Incident_2026-12-14");
        File expired = clip(usb,"20261207_172900");
        File retained = clip(usb,"20261207_173100");
        File foreign = Files.createFile(root.resolve("usb/unrelated.mp4")).toFile();
        File legacy = new File(usb,"cam_20261201_172900_000"+ID+"_60000ms-save.mp4");
        Files.write(legacy.toPath(), PAYLOAD);
        File midnight = clip(usb,"20261212_235900");
        File yesterday = clip(usb,"20261213_153000");
        File before = clip(usb,"20261212_235500");
        File current = clip(gu,"20261214_173200");
        File after = clip(gu,"20261214_173501");
        File partial = new File(gu,current.getName().replace("_300000ms.mp4",".partial.mp4"));
        check(current.renameTo(partial),"create active clip");
        VideoArchive.request(gu,NOW);
        archive(gu,null,7);
        archive(gu,usb,7);
        check(VideoArchive.pending(gu) && !incident.exists() && partial.exists(),"wait for keyframe");
        check(partial.renameTo(current),"publish");
        archive(gu,usb,7);
        check(!expired.exists() && retained.exists() && foreign.exists() && legacy.exists(),"7 days");
        check(!current.exists() && !after.exists() && !VideoArchive.pending(gu),"move after success");
        check(incident.list().length == 3 && before.exists(),"time bounds");
        for (File f:new File[]{midnight,yesterday,current}) {
            check(Arrays.equals(PAYLOAD,Files.readAllBytes(new File(incident,f.getName()).toPath())),"incident contents");
            check(new File(usb,f.getName()).exists(),"original in archive");
        }
        VideoArchive.request(gu,NOW.plusMinutes(1));
        archive(gu,usb,1);
        check(incident.list().length==4 && !retained.exists() && !yesterday.exists(),"repeat and prune");
        File retry = clip(gu,"20261214_173600");
        File conflict = new File(usb,retry.getName());
        Files.write(conflict.toPath(),new byte[PAYLOAD.length]);
        try {
            archive(gu,usb,7);
            throw new AssertionError("missed incorrect digest");
        } catch (IOException expected) {
            check(retry.isFile() && conflict.isFile(),"keep both files");
        }
        Files.write(conflict.toPath(),PAYLOAD);
        archive(gu,usb,7);
        check(!retry.exists(),"recover verified copy");
        File interrupted = clip(gu,"20261214_173700");
        File temp = new File(usb,"."+interrupted.getName()+".copying");
        Files.write(temp.toPath(),new byte[29]);
        archive(gu,usb,7);
        check(!temp.exists() && !interrupted.exists(),"interrupted copy retried");
        File noSpace = clip(gu,"20261214_173800");
        File full = new File(usb.getAbsolutePath()) {
            @Override public long getUsableSpace() {return 0;}
        };
        try {
            archive(gu,full,7);
            throw new AssertionError("missed full USB");
        } catch (IOException expected) {
            check(noSpace.exists() && incident.list().length==4 && conflict.exists(),"full USB");
        }
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            for (Path path:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(path);
        }
        System.out.println("PASS");
    }
}
