package dev.vakdeveloper.camrecorder;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

public final class IncidentArchiveTest {
    private static void check(boolean test,String what) {
        if(!test) throw new AssertionError(what);
    }
    private static File write(File dir,String name,int value) throws IOException {
        return Files.write(new File(dir,name).toPath(),new byte[]{(byte)value}).toFile();
    }
    private static void backup() throws Exception {
        Path root=Files.createTempDirectory("incident-backup-");
        File gu=Files.createDirectory(root.resolve("clips")).toFile();
        File usb=Files.createDirectory(root.resolve("usb")).toFile();
        String day="Incident_2026-12-27",name="CamRecorder_27.12.2026_11-53-08.mp4";
        File huDay=new File(VideoArchive.incidents(gu),day);
        check(huDay.mkdirs(),"create local incident");
        File source=new File(huDay,name);
        byte[] data=new byte[700000];
        new Random(123).nextBytes(data);
        Files.write(source.toPath(),data);
        File usbDay=new File(usb,day);
        File target=new File(usbDay,name),temp=new File(usbDay,"."+name+".copying");
        VideoArchive archive=new VideoArchive(gu,usb,7,LocalDateTime.now(),m->{});
        VideoArchive.BackupProgress quiet=(i,n,v)->{};
        int[] ticks={0};
        try {
            archive.backupIncidents(()->++ticks[0]<4,quiet);
            throw new AssertionError("interrupted operation");
        } catch(InterruptedIOException expected) {}
        check(!target.exists() && !temp.exists() && source.isFile(),"no partial published");
        try {
            archive.backupIncidents(()->true,(i,n,verify)->{
                if(verify && temp.exists()) {
                    try(RandomAccessFile f1=new RandomAccessFile(temp,"rw")) { f1.write(data[0]^1); }
                    catch(IOException e){ throw new AssertionError(e); }
                }
            });
            throw new AssertionError("missed SHA-256 mismatch");
        } catch(IOException expected) {}
        check(!target.exists() && !temp.exists(),"reject corrupted copy");
        Files.write(temp.toPath(),new byte[]{9});
        check(archive.backupIncidents(()->true,quiet)==1 && !temp.exists(),"retry stale temporary file");
        check(Arrays.equals(data,Files.readAllBytes(target.toPath())) && source.isFile(),"verified copy; HU retained");
        check(archive.backupIncidents(()->true,quiet)==0 && usbDay.list().length==1,"no duplicates");
        byte[] other=data.clone(); other[0]^=1;
        Files.write(target.toPath(),other);
        check(archive.backupIncidents(()->true,quiet)==1 && usbDay.list().length==2,"same name and size; different content");
        check(Arrays.equals(other,Files.readAllBytes(target.toPath())),"existing USB file not overwritten");
        Files.delete(target.toPath());
        check(archive.backupIncidents(()->true,quiet)==0 && usbDay.list().length==1,"find matching suffix after gap");
        check(Arrays.equals(data,Files.readAllBytes(source.toPath())),"original unchanged");
    }

    private static void rotatingDuringChoice() throws Exception {
        File dir=Files.createTempDirectory("incident-rotation-").toFile();
        LocalDateTime at=LocalDateTime.parse("2027-01-01T10:10:05.321");
        File oldest=write(dir,ClipNames.name(at.minusHours(2),1,false),1);
        File previous=write(dir,ClipNames.name(at.minusMinutes(8),1,false),2);
        File current=write(dir,ClipNames.name(at.minusMinutes(3),1,false),3);
        IncidentRequest request=IncidentRequest.begin(at,true);
        request.enqueue(dir,true,true);
        VideoArchive.reserveInternal(dir,3,1,0);
        check(!oldest.exists() && previous.exists() && current.exists(),"keep recording during countdown");
        request.release();
    }

    private static void eventWindows() throws Exception {
        Path root=Files.createTempDirectory("incident-window-");
        File gu=Files.createDirectory(root.resolve("clips")).toFile();
        File usb=Files.createDirectory(root.resolve("usb")).toFile();
        LocalDateTime at=LocalDateTime.parse("2027-01-01T00:10:05.321");
        VideoArchive archive=new VideoArchive(gu,usb,7,at,m->{});
        File current=write(usb,ClipNames.name(at.minusMinutes(2),1,false),1);
        File boundary=write(usb,ClipNames.name(at.minusMinutes(32),1,false),2);
        File old=write(usb,ClipNames.name(at.minusMinutes(44),1,false),3);
        File future=write(usb,ClipNames.name(at.plusMinutes(1),1,false),4);
        IncidentRequest request=IncidentRequest.begin(at,true);
        request.enqueue(gu,false,true);
        archive.run();
        check(IncidentArchive.scan(usb,"usb").isEmpty(),"wait for keyframe");
        request.closed(current.getName(),true);
        archive.run();
        File folder=new File(usb,"Incidents/01.01.2027_00-10-05");
        check(!folder.exists() && current.isFile(),"no published copy during countdown");
        check(VideoArchive.hasIncident(gu),"window still pending");
        File next=write(usb,ClipNames.name(at,1,false),7);
        File diagnostic=write(usb,current.getName().replace(".mp4","-test.mp4"),3);
        request.confirm(30);
        archive.run();
        check(folder.list().length==2 && new File(folder,boundary.getName()).isFile(),"midnight overlap included");
        check(new File(folder,current.getName()).isFile() && diagnostic.isFile(),"current kept, test excluded");
        IncidentRequest cancelled=IncidentRequest.begin(at.plusSeconds(3),true);
        cancelled.enqueue(gu,false,true);
        cancelled.closed(current.getName(),true);
        archive.run();
        cancelled.cancel();
        archive.run();
        check(current.isFile() && !VideoArchive.hasIncident(gu) && IncidentArchive.scan(usb,"usb").size()==1,"cancel after cut");
        IncidentRequest early=IncidentRequest.begin(at.plusSeconds(4),true);
        early.cancel();
        check(!early.enqueue(gu,true,false) && !VideoArchive.hasIncident(gu),"cancel before service");
        check(diagnostic.delete(),"clean test file");
        check(!new File(folder,old.getName()).exists() && !new File(folder,future.getName()).exists(),"exclude out of range");
        check(!new File(folder,next.getName()).exists() && next.delete(),"exclude later segment in same second");
        IncidentRequest second=IncidentRequest.begin(at.plusSeconds(2),true);
        second.enqueue(gu,false,false);
        second.confirm(60);
        second.release(); // restart after a user-selected interval
        archive.run();
        List<IncidentArchive> events=IncidentArchive.scan(usb,"usb");
        check(events.size()==2 && events.get(0).clips.size()==3,"independent hour on same day");
        IncidentArchive group=events.get(0);
        IncidentArchive.Clip chosen=group.clips.get(1);
        IncidentArchive single=group.only(chosen);
        check(single.bytes==chosen.size && single.deleteCopies()==1 && !chosen.file.exists(),"only chosen incident clip");
        check(group.valid(group.clips.get(0)) && group.valid(group.clips.get(2)),"other incident clips remain");
        check(IncidentArchive.scan(usb,"usb").get(0).deleteCopies()==2 && folder.list().length==2,"delete remaining event");
        IncidentRequest local=IncidentRequest.begin(at.plusMinutes(1),true);
        local.confirm(15);
        local.enqueue(gu,true,false);
        write(gu,current.getName(),5);
        write(gu,boundary.getName(),6);
        check(archive.saveLocalIncidents(),"HU save");
        check(archive.backupIncidents(()->true,(i,n,v)->{})==1,"timed HU backup");
        check(IncidentArchive.scan(usb,"usb").get(0).clips.size()==1,"timed backup visible");
        IncidentRequest fallback=IncidentRequest.begin(at.plusSeconds(4),true);
        fallback.enqueue(gu,false,false);
        fallback.release();
        archive.run();
        check(!VideoArchive.hasIncident(gu) && new File(usb,"Incidents/01.01.2027_00-10-09").list().length==4,
                "pending countdown defaults to 30 minutes after restart");
    }

    private static void manualCopy() throws Exception {
        Path root=Files.createTempDirectory("event-copy");
        File hu=Files.createDirectory(root.resolve("clips")).toFile();
        File usb=Files.createDirectory(root.resolve("Records")).toFile();
        File folder=new File(VideoArchive.incidents(hu),"28.12.2026_16-25-00");
        check(folder.mkdirs(),"make group");
        write(folder,"CamRecorder_28.12.2026_16-20-00.mp4",1);
        write(folder,"CamRecorder_28.12.2026_16-25-00.mp4",2);
        IncidentArchive original=IncidentArchive.scan(VideoArchive.incidents(hu),"hu").get(0);
        VideoArchive v=new VideoArchive(hu,usb,7,LocalDateTime.now(),m->{});
        VideoArchive.BackupProgress quiet=(i,n,b)->{};
        check(v.copyIncident(original.only(original.clips.get(0)),false,()->true,quiet)==1,"single to USB");
        List<IncidentArchive> remote=IncidentArchive.scan(usb,"usb");
        Set<IncidentArchive.Clip> matched=new HashSet<>();
        v.matchIncident(original,remote,matched,()->true);
        check(matched.size()==2 && matched.contains(original.clips.get(0)),"partial status");
        check(v.copyIncident(original,false,()->true,quiet)==1,"only missing file");
        check(v.copyIncident(original,false,()->true,quiet)==0,"no duplicates");
        check(folder.list().length==2,"keeps originals");
        IncidentArchive group=IncidentArchive.scan(usb,"usb").get(0);
        check(group.clips.size()==2,"correct USB folder");
        Files.write(group.clips.get(0).file.toPath(),new byte[]{9});
        group=IncidentArchive.scan(usb,"usb").get(0);
        matched.clear();
        v.matchIncident(original,Collections.singletonList(group),matched,()->true);
        check(matched.size()==2,"different contents not verified");
        check(v.copyIncident(group,true,()->true,quiet)==1,"USB to HU avoids collision");
        check(folder.list().length==3 && group.valid(group.clips.get(0)),"both originals kept");
        check(v.copyIncident(group,true,()->true,quiet)==0,"reverse deduplication");
    }

    public static void main(String[] args) throws Exception {
        manualCopy();
        rotatingDuringChoice();
        eventWindows();
        backup();
        Path root=Files.createTempDirectory("cam-incident-");
        File gu=Files.createDirectory(root.resolve("clips")).toFile();
        File samples=Files.createDirectory(root.resolve("samples")).toFile();
        File usb=Files.createDirectory(root.resolve("usb")).toFile();
        LocalDateTime now=LocalDateTime.parse("2027-01-01T11:53:08");
        String name="CamRecorder_01.01.2027_11-53-08.mp4";
        String partial="cam_20270101_115308_500_0123456789abcdef0123456789abcdef.partial.mp4";
        ArchiveDirectory dir=new ArchiveDirectory.Direct(gu);
        check(ClipNames.free(partial,false,dir).equals(name),"readable names");
        File first=write(gu,name,1);
        String second=ClipNames.free(partial,false,dir);
        check(second.equals("CamRecorder_01.01.2027_11-53-08-2.mp4"),"same second");
        File two=write(gu,second,2);
        File prev=write(gu,"CamRecorder_31.12.2026_23-59-30.mp4",3);
        File legacy=write(gu,"cam_20261230_115308_500_0123456789abcdef0123456789abcdef_300000ms.mp4",4);
        File invalid=write(gu,"CamRecorder_31.02.2026_23-59-30.mp4",5);
        check(VideoArchive.snapshot(gu).equals(Arrays.asList(legacy,prev,first,two)),"mixed formats ordered by date");
        File incidentRoot=VideoArchive.incidents(gu);
        VideoArchive.request(gu,now,true);
        check(VideoArchive.clearLocal(gu,samples,VideoArchive.snapshot(gu))==0,"pending protected");
        new VideoArchive(gu,null,7,now,m->{}).run();
        check(!VideoArchive.hasIncident(gu),"offline save finished");
        List<IncidentArchive> days=IncidentArchive.scan(incidentRoot,"local");
        check(days.size()==1 && days.get(0).clips.size()==3 && days.get(0).bytes==3,"two days");
        IncidentArchive day=days.get(0);
        File folder=day.clips.get(0).file.getParentFile();
        File other=write(folder,"notes.txt",8);
        VideoArchive.request(gu,now,true);
        new VideoArchive(gu,null,7,now,m->{}).run();
        check(IncidentArchive.scan(incidentRoot,"local").get(0).clips.size()==3,"idempotent");
        check(VideoArchive.clearLocal(gu,samples,VideoArchive.snapshot(gu,folder))==4 && invalid.exists(),"only normal clips cleared");
        for(IncidentArchive.Clip c:day.clips) check(day.valid(c),"incident still playable");
        File source=write(gu,name,1);
        File usbOriginal=write(usb,name,6);
        VideoArchive.request(gu,now);
        new VideoArchive(gu,usb,7,now,m->{}).run();
        check(!source.exists() && Files.readAllBytes(usbOriginal.toPath())[0]==6 &&
             Files.readAllBytes(new File(usb,second).toPath())[0]==1,"move conflict preserved");
        IncidentArchive usbDay=IncidentArchive.scan(usb,"usb").get(0);
        check(usbDay.clips.size()==2,"both saved");
        File extra=write(folder,"CamRecorder_01.01.2027_11-54-00.mp4",9);
        check(day.deleteCopies()==3 && other.exists() && extra.exists(),"delete only confirmed clips");
        check(usbDay.clips.get(0).file.exists(),"HU delete leaves USB");
        check(usbDay.deleteCopies()==2 && usbOriginal.exists() && extra.exists(),"USB delete leaves originals and HU");
        check(IncidentArchive.scan(usb,"usb").isEmpty(),"rescan empty");
        IncidentNotice notice=new IncidentNotice();
        notice.set("saved",2000,10000);
        check(notice.display("USB",11999).equals("saved") && notice.display("USB",12000).equals("USB"),"success timeout");
        notice.set("error",5000,30000);
        check(notice.display("USB",35000).equals("USB"),"error timeout");
        System.out.println("Incident archive OK");
    }
}
