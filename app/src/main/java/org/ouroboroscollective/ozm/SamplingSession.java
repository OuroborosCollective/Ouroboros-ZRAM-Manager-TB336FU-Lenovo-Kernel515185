package org.ouroboroscollective.ozm;

import android.os.SystemClock;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One measurement worker, monotonically increasing sequence numbers, bounded history. */
public final class SamplingSession implements AutoCloseable {
    public static final int MAX_SAMPLES = 120;
    public static final long BINDER_TIMEOUT_MILLIS = 3_000;
    public static final long VISIBLE_INTERVAL_SECONDS = 5;
    private static final long INTERVAL_NANOS = VISIBLE_INTERVAL_SECONDS * 1_000_000_000L;
    private static final long MAX_SOURCE_TIMEOUT_MILLIS = 60_000;

    public interface Source {
        SampleCodec.Sample read(long session, long seq) throws Exception;

        /** Local procfs/property reads and Binder calls have different bounded budgets. */
        default long timeoutMillis() {
            return 15_000;
        }
    }

    public interface Listener {
        void onSample(SampleCodec.Sample sample);
        void onError(Exception error);
    }

    private final long session = Math.max(1, SystemClock.elapsedRealtimeNanos());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final Object stateLock = new Object();
    private final Object measurementLock = new Object();
    private final ArrayDeque<SampleCodec.Sample> history = new ArrayDeque<>();
    private long sequence;
    private long lastFinishedNanos;
    private long generation;
    private boolean closed;
    private ScheduledFuture<?> periodic;
    private Future<?> activeMeasurement;

    /** Hand measurement is immediate; the periodic path applies the visible-window spacing. */
    public SampleCodec.Sample measure(Source source) throws Exception {
        return measureInternal(source, false);
    }

    private SampleCodec.Sample measureInternal(Source source, boolean periodicRead) throws Exception {
        if (source == null) throw new IllegalArgumentException("SOURCE");
        // Only measurements serialize on this lock. Stop/close never wait for a Binder call.
        synchronized (measurementLock) {
            final long expectedGeneration;
            synchronized (stateLock) {
                if (closed) throw new IllegalStateException("CLOSED");
                expectedGeneration = generation;
            }
            if (periodicRead && lastFinishedNanos > 0) {
                long elapsed = SystemClock.elapsedRealtimeNanos() - lastFinishedNanos;
                long remaining = INTERVAL_NANOS - elapsed;
                if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
            }
            final long current;
            synchronized (stateLock) {
                if (closed || generation != expectedGeneration)
                    throw new IllegalStateException("STALE_MEASUREMENT");
                if (sequence == Long.MAX_VALUE)
                    throw new IllegalStateException("SEQUENCE_EXHAUSTED");
                current = ++sequence;
            }
            final long timeoutMillis = source.timeoutMillis();
            if (timeoutMillis <= 0) throw new IllegalArgumentException("TIMEOUT");
            final long boundedTimeout = Math.min(timeoutMillis, MAX_SOURCE_TIMEOUT_MILLIS);
            Future<SampleCodec.Sample> future = null;
            try {
                future = worker.submit(() -> source.read(session, current));
                synchronized (stateLock) {
                    if (closed || generation != expectedGeneration) {
                        future.cancel(true);
                        throw new IllegalStateException("STALE_MEASUREMENT");
                    }
                    activeMeasurement = future;
                }
                SampleCodec.Sample sample = future.get(boundedTimeout, TimeUnit.MILLISECONDS);
                if (sample == null) throw new TimeoutException("EMPTY_SAMPLE");
                if (sample.seq() != current || sample.session() != session)
                    throw new TimeoutException("STALE_SAMPLE");
                synchronized (stateLock) {
                    if (closed || generation != expectedGeneration || activeMeasurement != future)
                        throw new IllegalStateException("STALE_MEASUREMENT");
                    history.addLast(sample);
                    while (history.size() > MAX_SAMPLES) history.removeFirst();
                }
                return sample;
            } catch (TimeoutException e) {
                if (future != null) future.cancel(true);
                throw e;
            } catch (InterruptedException e) {
                if (future != null) future.cancel(true);
                Thread.currentThread().interrupt();
                throw e;
            } catch (CancellationException e) {
                throw new IllegalStateException("MEASUREMENT_CANCELLED", e);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof Exception) throw (Exception) cause;
                throw new IllegalStateException("Measurement failed", cause);
            } finally {
                if (future != null) {
                    synchronized (stateLock) {
                        if (activeMeasurement == future) activeMeasurement = null;
                    }
                }
                lastFinishedNanos = SystemClock.elapsedRealtimeNanos();
            }
        }
    }

    public void startPeriodic(Source source, Listener listener) {
        if (source == null || listener == null) throw new IllegalArgumentException("ARGS");
        synchronized (stateLock) {
            if (closed) throw new IllegalStateException("CLOSED");
            if (periodic != null) return;
            try {
                periodic = timer.scheduleWithFixedDelay(() -> {
                    try {
                        listener.onSample(measureInternal(source, true));
                    } catch (Exception e) {
                        try {
                            listener.onError(e);
                        } catch (RuntimeException ignored) {
                            // A UI callback must not leave an uncontrolled polling loop.
                        }
                    }
                }, 0, VISIBLE_INTERVAL_SECONDS, TimeUnit.SECONDS);
            } catch (RuntimeException e) {
                periodic = null;
                throw e;
            }
        }
    }

    public void stopPeriodic() {
        final Future<?> active;
        synchronized (stateLock) {
            generation++;
            if (periodic != null) {
                periodic.cancel(true);
                periodic = null;
            }
            active = activeMeasurement;
        }
        if (active != null) active.cancel(true);
    }

    public List<SampleCodec.Sample> recent() {
        synchronized (stateLock) {
            return List.copyOf(history);
        }
    }

    @Override public void close() {
        final Future<?> active;
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            generation++;
            if (periodic != null) {
                periodic.cancel(true);
                periodic = null;
            }
            active = activeMeasurement;
        }
        if (active != null) active.cancel(true);
        timer.shutdownNow();
        worker.shutdownNow();
        synchronized (stateLock) {
            history.clear();
        }
    }
}
