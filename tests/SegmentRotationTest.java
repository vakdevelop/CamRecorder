package dev.vakdeveloper.camrecorder;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class SegmentRotationTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    private static class File implements SegmentRotation.Output {
        int closed,discarded;
        public void finish() throws Exception { closed++; }
        public void discard() { discarded++; }
    }

    private static void ready(SegmentRotation<File> rotation) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
        while (!rotation.ready()) {
            rotation.check();
            check(System.nanoTime()<deadline);
            Thread.sleep(1);
        }
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        check(latch.await(4,TimeUnit.SECONDS));
    }

    public static void main(String[] args) throws Exception {
        SegmentRotation<File> rotation=new SegmentRotation<>();
        CountDownLatch opening=new CountDownLatch(1),allowOpen=new CountDownLatch(1);
        CountDownLatch closing=new CountDownLatch(1),allowClose=new CountDownLatch(1);
        Thread producer=Thread.currentThread();
        File first=new File() {
            public void finish() throws Exception {
                check(Thread.currentThread()!=producer);
                closing.countDown();
                await(allowClose);
                super.finish();
            }
        };
        File second=new File(),unused=new File();
        try {
            rotation.prepare(()->{
                check(Thread.currentThread()!=producer);
                opening.countDown();
                await(allowOpen);
                return second;
            });
            await(opening);
            check(!rotation.ready());
            rotation.prepare(()->{throw new AssertionError("duplicate preparation");});
            allowOpen.countDown();
            ready(rotation);
            check(rotation.rotate(first)==second);
            await(closing);
            // Frame admission must not wait on the previous file.
            rotation.check();
            check(first.closed==0 && second.closed==0);
            rotation.prepare(()->unused);
            check(!rotation.ready());
            allowClose.countDown();
            ready(rotation);
            check(first.closed==1);
        } finally {
            allowOpen.countDown();
            allowClose.countDown();
            rotation.stop();
        }
        check(unused.discarded==1 && second.discarded==0);

        SegmentRotation<File> eject=new SegmentRotation<>();
        File stale=new File(),fresh=new File();
        try {
            eject.prepare(()->stale);
            eject.invalidate();
            for(int i=0;i<3000 && !eject.ready();i++) {
                eject.check();
                eject.prepare(()->fresh);
                Thread.sleep(1);
            }
            check(eject.ready() && stale.discarded==1);
            check(eject.rotate(second)==fresh);
        } finally { eject.stop(); }
        check(second.closed==1 && fresh.discarded==0);

        SegmentRotation<File> failure=new SegmentRotation<>();
        try {
            failure.prepare(()->{ throw new IOException("no space"); });
            ready(failure);
            try { failure.rotate(fresh); throw new AssertionError(); }
            catch (IOException expected) { check(fresh.closed==0); }
        } finally { failure.stop(); }
        System.out.println("Segment rotation OK");
    }
}
