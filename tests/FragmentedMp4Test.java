package dev.vakdeveloper.camrecorder;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Container invariants only. Synthetic NAL units are not decodable video. */
public final class FragmentedMp4Test {
    private static final String NAME="unique.partial.mp4";
    private static final long PERIOD=50000;

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static void record(Path path,boolean interrupt) throws IOException {
        ByteBuffer csd=ByteBuffer.wrap(new byte[]{0,0,0,1,103,66,0,31,0,0,0,1,104,1});
        Mp4Video video=new Mp4Video(false,640,480,csd);
        try (RandomAccessFile disk=new RandomAccessFile(path.toFile(),"rw")) {
            disk.setLength(0);
            FileChannel f=disk.getChannel();
            FragmentedMp4 movie=new FragmentedMp4(video,NAME,f,new CaptureTiming.Stage());
            for (int i=0;i<120;i++) {
                boolean key=i%20==0;
                byte[] data={0,0,0,1,(byte)(key?101:65),(byte)i};
                if (interrupt && i==60) {
                    // Failed flush right before a keyframe. Replay that sample once.
                    try (RandomAccessFile other=new RandomAccessFile(path.toFile(),"rw")) {
                        check(movie.resume(other.getChannel()));
                    }
                    try {
                        movie.sample(ByteBuffer.wrap(data),i*PERIOD,key);
                        throw new AssertionError("closed channel accepted");
                    } catch (ClosedChannelException expected) {}
                    disk.seek(disk.length());
                    disk.write(new byte[47]);
                    check(movie.resume(f));
                }
                if (interrupt && i==85) {
                    disk.setLength(disk.length()-33);
                    check(movie.resume(f));
                }
                movie.sample(ByteBuffer.wrap(data),i*PERIOD,key);
            }
            movie.flush(120*PERIOD);
        }
    }

    // Exercise the asynchronous queue and real MP4 file together, including a
    // second interruption after the timestamp origin has already shifted.
    private static void queued(Path path) throws Exception {
        ByteBuffer csd=ByteBuffer.wrap(new byte[]{0,0,0,1,103,66,0,31,0,0,0,1,104,1});
        Mp4Video video=new Mp4Video(false,640,480,csd);
        class Disk implements UsbFrameWriter.Sink {
            final CountDownLatch[] detached={new CountDownLatch(1),new CountDownLatch(1)};
            final CountDownLatch[] drained={new CountDownLatch(1),new CountDownLatch(1)};
            RandomAccessFile file;
            FragmentedMp4 mp4;
            volatile boolean mounted=true;
            int failures,completed;
            long offset,last=-1;
            Disk() throws IOException {
                file=new RandomAccessFile(path.toFile(),"rw");
                file.setLength(0);
                mp4=new FragmentedMp4(video,NAME,file.getChannel(),new CaptureTiming.Stage());
            }
            @Override public boolean recoverable() { return true; }
            @Override public long fragmentStartUs() { return mp4.fragmentStartUs(); }
            @Override public void disconnect() {
                mounted=false;
                detached[failures-1].countDown();
            }
            @Override public void reopen(long firstUs) throws IOException {
                if (!mounted) throw new IOException("offline");
                file=new RandomAccessFile(path.toFile(),"rw");
                if (!mp4.resume(file.getChannel())) throw new IOException("invalid checkpoint");
                offset=firstUs;
            }
            @Override public void write(ByteBuffer data,long pts,int flags) throws IOException {
                pts+=offset;
                if (pts<=last) return;
                if ((failures==0 && pts==60*PERIOD) || (failures==1 && pts==100*PERIOD)) {
                    failures++;
                    file.close(); // Force EIO on the keyframe that flushes the previous group.
                }
                mp4.sample(data,pts,flags==1);
                last=pts;
            }
            @Override public void recoveryEnded(long elapsed,int restored,int lost) {
                if (lost==0 && restored==10) drained[completed++].countDown();
            }
            @Override public void finish() throws IOException {
                mp4.flush(last+PERIOD);
                file.close();
            }
        }
        Disk disk=new Disk();
        UsbFrameWriter writer=new UsbFrameWriter(disk);
        try {
            for(int i=0;i<120;i++) {
                boolean key=i%20==0;
                byte[] data={0,0,0,1,(byte)(key?101:65),(byte)i};
                writer.submit(ByteBuffer.wrap(data),0,data.length,i*PERIOD,key?1:0);
                if (i==60 || i==100) check(disk.detached[i==60?0:1].await(3,TimeUnit.SECONDS));
                if (i==69 || i==109) {
                    disk.mounted=true;
                    check(disk.drained[i==69?0:1].await(3,TimeUnit.SECONDS));
                }
            }
        } finally {
            writer.finish();
        }
        check(disk.completed==2);
    }

    public static void main(String[] args) throws Exception {
        Path path=Files.createTempFile("cam-test-", ".mp4");
        try {
            record(path,false);
            byte[] reference=Files.readAllBytes(path);
            queued(path);
            check(Arrays.equals(reference,Files.readAllBytes(path)));
            record(path,true);
            check(Arrays.equals(reference,Files.readAllBytes(path)));
            try (RandomAccessFile disk=new RandomAccessFile(path.toFile(),"rw")) {
                FileChannel f=disk.getChannel();
                check(FragmentedMp4.recover(f,"other.partial.mp4")==0);
                check(FragmentedMp4.recover(f,NAME)==6000);
                disk.setLength(reference.length-1);
                check(FragmentedMp4.recover(f,NAME)==5000);
                check(disk.length()<reference.length-1);
                check(FragmentedMp4.recover(f,NAME)==5000);
                disk.seek(disk.length()-1);
                disk.write(123);
                byte[] damaged=Files.readAllBytes(path);
                check(FragmentedMp4.recover(f,NAME)==0);
                check(Arrays.equals(damaged,Files.readAllBytes(path)));
                disk.seek(0);
                disk.write(new byte[128]);
                check(FragmentedMp4.recover(f,NAME)==0);
                check(disk.length()==damaged.length);
            }
            byte[] lengths=new byte[304];
            ByteBuffer.wrap(lengths).putInt(300);
            Mp4Video.split(lengths,(offset,n)->check(offset==4 && n==300));
            System.out.println("FragmentedMp4Test OK");
        } finally { Files.deleteIfExists(path); }
    }
}
