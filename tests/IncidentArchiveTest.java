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
    public static void main(String[] args) throws Exception {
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
