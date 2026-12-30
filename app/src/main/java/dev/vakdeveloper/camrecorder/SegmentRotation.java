package dev.vakdeveloper.camrecorder;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Single capture-thread owner. At most one spare file and one retiring file.
 * No filesystem work or waiting on unfinished tasks on the normal frame path. */
final class SegmentRotation<T extends SegmentRotation.Output> {
    interface Output {
        void finish() throws Exception;
        void discard();
    }

    private final ExecutorService io=Executors.newSingleThreadExecutor(
            task -> new Thread(task,"MP4 rotation"));
    private Future<T> spare;
    private Future<?> retiring;
    private boolean stale;

    void prepare(Callable<T> open) {
        if (spare==null) {
            spare=io.submit(open);
            stale=false;
        }
    }

    void invalidate() { if (spare!=null) stale=true; }

    private static <V> V result(Future<V> job) throws Exception {
        boolean interrupted=false;
        try {
            for (;;) {
                try { return job.get(); }
                catch (InterruptedException e) { interrupted=true; }
                catch (ExecutionException e) {
                    Throwable cause=e.getCause();
                    if (cause instanceof Exception) throw (Exception)cause;
                    throw new IllegalStateException(cause);
                }
            }
        } finally { if (interrupted) Thread.currentThread().interrupt(); }
    }

    void check() throws Exception {
        if (retiring!=null && retiring.isDone()) {
            Future<?> previous=retiring;
            retiring=null;
            result(previous);
        }
        if (stale && retiring==null && spare.isDone()) {
            T unused=takeUnused();
            if (unused!=null) retiring=io.submit(unused::discard);
        }
    }

    private T takeUnused() {
        Future<T> next=spare;
        spare=null;
        stale=false;
        if (next==null) return null;
        // A failed speculative open has no file to discard.
        try { return result(next); } catch (Exception ignored) { return null; }
    }

    boolean ready() { return !stale && spare!=null && spare.isDone() && retiring==null; }

    T rotate(T current) throws Exception {
        if (!ready()) throw new IllegalStateException("Output not ready");
        Future<T> next=spare;
        spare=null;
        T opened=result(next);
        retiring=io.submit(() -> { current.finish(); return null; });
        return opened;
    }

    // Only shutdown may block. Preserve the order of incident callbacks and file reports.
    void stop() throws Exception {
        io.shutdown();
        try {
            if (retiring!=null) result(retiring);
        } finally {
            retiring=null;
            T unused=takeUnused();
            if (unused!=null) unused.discard();
        }
    }
}
