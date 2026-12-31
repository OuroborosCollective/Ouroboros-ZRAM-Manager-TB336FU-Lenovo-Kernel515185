package org.ouroboroscollective.ozm;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.RemoteException;

import org.ouroboroscollective.ozm.core.MemoryFacts;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import rikka.shizuku.Shizuku;

/** Shizuku lifecycle and validated read-only UserService connection. */
public final class ShizukuBridge implements AutoCloseable {
    public static final int PERMISSION_REQUEST = 41;
    public static final int SHELL_UID = 2000;
    public static final int MIN_SERVER_API = 13;
    private static final long BINDER_TIMEOUT_SECONDS = 3;
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern CAP_EFF = Pattern.compile("[A-Fa-f0-9]{1,16}");

    public enum State { LOCAL, PERMISSION_REQUESTED, BINDING, CONNECTED, DENIED, OFFLINE, ERROR }

    public interface Listener {
        void onState(State state, String detail);
    }

    private final Context context;
    private final Listener listener;
    private final ExecutorService binderWorker = Executors.newSingleThreadExecutor();
    // Identity validation waits for a Binder result off the main thread. It must not use
    // binderWorker itself, because that worker executes the Binder call being awaited.
    private final ExecutorService connectionWorker = Executors.newSingleThreadExecutor();
    private final Object lock = new Object();

    private boolean started;
    private boolean closed;
    private boolean permissionRequested;
    private int permissionGeneration;
    private int permissionAttemptGeneration = -1;
    private int generation;
    private boolean bound;
    private boolean bindRequested;
    private Shizuku.UserServiceArgs args;
    private ServiceConnection connection;
    private IReadProbe probe;
    private volatile State state = State.LOCAL;

    private final Shizuku.OnBinderReceivedListener binderReceived = this::onBinderReceived;
    private final Shizuku.OnBinderDeadListener binderDead = this::onBinderDead;
    private final Shizuku.OnRequestPermissionResultListener permissionResult =
            this::onPermissionResult;

    public ShizukuBridge(Context context, Listener listener) {
        if (context == null || listener == null) throw new IllegalArgumentException("ARGS");
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.listener = listener;
    }

    /** Registers each listener once; an existing binder is only observed, never auto-bound. */
    public void start() {
        synchronized (lock) {
            if (closed) throw new IllegalStateException("CLOSED");
            if (started) return;
            started = true;
            generation++;
            permissionAttemptGeneration = -1;
        }
        boolean received = false;
        boolean dead = false;
        boolean permission = false;
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceived);
            received = true;
            Shizuku.addBinderDeadListener(binderDead);
            dead = true;
            Shizuku.addRequestPermissionResultListener(permissionResult);
            permission = true;
        } catch (RuntimeException e) {
            if (received) removeBinderReceivedListener();
            if (dead) removeBinderDeadListener();
            if (permission) removePermissionResultListener();
            synchronized (lock) {
                started = false;
                generation++;
            }
            setState(State.ERROR, "SHIZUKU_LISTENER_FAILED");
            return;
        }
        setState(State.LOCAL, "LOCAL");
    }

    public void connect() {
        if (!isStarted()) return;
        try {
            if (!Shizuku.pingBinder()) {
                setState(State.OFFLINE, "SHIZUKU_OFFLINE");
                return;
            }
        } catch (RuntimeException e) {
            setState(State.OFFLINE, "SHIZUKU_OFFLINE");
            return;
        }
        try {
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                if (Shizuku.shouldShowRequestPermissionRationale()) {
                    setState(State.DENIED, "PERMISSION_DENIED");
                    return;
                }
                requestPermission();
                return;
            }
        } catch (RuntimeException e) {
            setState(State.ERROR, "PERMISSION_CHECK_FAILED");
            return;
        }
        final int uid;
        final int version;
        try {
            uid = Shizuku.getUid();
            version = Shizuku.getVersion();
        } catch (RuntimeException e) {
            setState(State.OFFLINE, "SHIZUKU_IDENTITY_UNAVAILABLE");
            return;
        }
        if (uid != SHELL_UID || version < MIN_SERVER_API) {
            setState(State.ERROR, uid == 0 ? "ROOT_REJECTED" : "UNSUPPORTED_SHIZUKU");
            return;
        }
        bind();
    }

    private void requestPermission() {
        final boolean pending;
        synchronized (lock) {
            pending = permissionRequested;
            if (!pending && permissionAttemptGeneration != generation) {
                permissionAttemptGeneration = generation;
                permissionRequested = true;
                permissionGeneration = generation;
            }
        }
        if (pending) {
            setState(State.PERMISSION_REQUESTED, "PERMISSION_PENDING");
            return;
        }
        synchronized (lock) {
            if (permissionAttemptGeneration != generation || !permissionRequested) {
                setState(State.DENIED, "PERMISSION_DENIED");
                return;
            }
        }
        setState(State.PERMISSION_REQUESTED, "PERMISSION_REQUESTED");
        try {
            Shizuku.requestPermission(PERMISSION_REQUEST);
        } catch (RuntimeException e) {
            synchronized (lock) {
                if (permissionGeneration == generation) permissionRequested = false;
            }
            setState(State.ERROR, "PERMISSION_REQUEST_FAILED");
        }
    }

    public void disconnect() {
        unbindInternal(true);
    }

    /** Stops polling/binding and unregisters listeners; a later start is a new generation. */
    public void stop() {
        final boolean wasStarted;
        synchronized (lock) {
            wasStarted = started;
            started = false;
            generation++;
            permissionRequested = false;
        }
        if (wasStarted) {
            // Each removal is independent: one Shizuku failure must not leave the other
            // listeners registered and able to deliver callbacks into a stopped generation.
            removeBinderReceivedListener();
            removeBinderDeadListener();
            removePermissionResultListener();
        }
        unbindInternal(false);
        setState(State.LOCAL, "STOPPED");
    }

    @Override public void close() {
        synchronized (lock) {
            if (closed) return;
            closed = true;
        }
        stop();
        binderWorker.shutdownNow();
        connectionWorker.shutdownNow();
    }

    public boolean isConnected() {
        synchronized (lock) {
            return started && !closed && bound && probe != null && state == State.CONNECTED;
        }
    }

    public State state() { return state; }

    /** Called by SamplingSession's single worker; no caller-provided command or path exists. */
    public SampleCodec.Sample read(long session, long seq) throws Exception {
        final IReadProbe current;
        final int expectedGeneration;
        synchronized (lock) {
            if (!started || closed || !bound || probe == null || state != State.CONNECTED)
                throw new IOException("OFFLINE");
            current = probe;
            expectedGeneration = generation;
        }
        String identityRaw = call(current, expectedGeneration, current::readIdentity);
        ensureCurrent(current, expectedGeneration);
        String memoryRaw = call(current, expectedGeneration, current::readMemory);
        ensureCurrent(current, expectedGeneration);
        String zramRaw = call(current, expectedGeneration, current::readZram);
        ensureCurrent(current, expectedGeneration);
        SampleCodec.Sample identity = parseIdentity(identityRaw);
        SampleCodec.Sample memory = SampleCodec.Sample.fromJson(memoryRaw);
        SampleCodec.Sample zram = SampleCodec.Sample.fromJson(zramRaw);
        return SampleCodec.mergeShell(List.of(identity, memory, zram), session, seq);
    }

    private String call(IReadProbe expected, int expectedGeneration, Callable<String> call)
            throws Exception {
        ensureCurrent(expected, expectedGeneration);
        final Future<String> future;
        try {
            future = binderWorker.submit(() -> {
                // A queued call from an older generation must not reach the remote service.
                ensureCurrent(expected, expectedGeneration);
                return call.call();
            });
        } catch (RuntimeException e) {
            throw new IOException("BINDER_WORKER_UNAVAILABLE", e);
        }
        try {
            String raw = future.get(BINDER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            ensureCurrent(expected, expectedGeneration);
            return raw;
        } catch (TimeoutException e) {
            future.cancel(true);
            throw e;
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException("BINDER_CALL_FAILED", cause);
        } catch (RuntimeException e) {
            future.cancel(true);
            throw new IOException("BINDER_CALL_FAILED", e);
        }
    }

    private void bind() {
        int bindGeneration = 0;
        Shizuku.UserServiceArgs newArgs = null;
        ServiceConnection newConnection = null;
        String staleBinding = null;
        synchronized (lock) {
            if (!started || closed || probe != null || bindRequested) return;
            if (args != null || connection != null) {
                staleBinding = "DISCONNECT_FIRST";
            } else {
                final int requestGeneration = ++generation;
                bindGeneration = requestGeneration;
                newArgs = new Shizuku.UserServiceArgs(
                        new ComponentName(context, ShellProbe.class))
                        .tag("ozm-read-v1").version(1)
                        .processNameSuffix("ozm_probe").daemon(false).debuggable(false);
                newConnection = new ServiceConnection() {
                    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                        ShizukuBridge.this.onServiceConnected(requestGeneration, binder);
                    }
                    @Override public void onServiceDisconnected(ComponentName name) {
                        ShizukuBridge.this.onServiceDisconnected(requestGeneration);
                    }
                };
                args = newArgs;
                connection = newConnection;
                bindRequested = true;
            }
        }
        if (staleBinding != null) {
            setState(State.ERROR, staleBinding);
            return;
        }
        setState(State.BINDING, "BINDING");
        try {
            Shizuku.bindUserService(newArgs, newConnection);
        } catch (IllegalStateException e) {
            bindingFailed(bindGeneration, "BINDER_NOT_READY");
        } catch (SecurityException e) {
            bindingFailed(bindGeneration, "BIND_PERMISSION_DENIED");
        } catch (RuntimeException e) {
            bindingFailed(bindGeneration, e.getCause() instanceof RemoteException
                    ? "BINDER_REMOTE_ERROR" : "BIND_FAILED");
        }
    }

    private void onServiceConnected(int bindGeneration, IBinder binder) {
        synchronized (lock) {
            if (!started || closed || generation != bindGeneration || !bindRequested) return;
        }
        if (binder == null || !binder.pingBinder()) {
            bindingFailed(bindGeneration, "INVALID_BINDER");
            return;
        }
        final IReadProbe candidate;
        try {
            candidate = IReadProbe.Stub.asInterface(binder);
            if (candidate == null) throw new IOException("NULL_PROBE");
        } catch (RuntimeException | IOException e) {
            bindingFailed(bindGeneration, "INVALID_PROBE");
            return;
        }
        try {
            // Return to the Android callback immediately; validation happens off-main.
            connectionWorker.execute(() -> validateCandidate(candidate, bindGeneration));
        } catch (RuntimeException e) {
            bindingFailed(bindGeneration, "VALIDATION_WORKER_UNAVAILABLE");
        }
    }

    private void validateCandidate(IReadProbe candidate, int bindGeneration) {
        Future<String> identity = null;
        try {
            ensureBindGeneration(bindGeneration);
            identity = binderWorker.submit(() -> {
                ensureBindGeneration(bindGeneration);
                return candidate.readIdentity();
            });
            String raw = identity.get(BINDER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            parseIdentity(raw);
            ensureBindGeneration(bindGeneration);
            synchronized (lock) {
                if (!started || closed || generation != bindGeneration) return;
                probe = candidate;
                bound = true;
                bindRequested = false;
            }
            setState(State.CONNECTED, "CONNECTED");
        } catch (TimeoutException e) {
            if (identity != null) identity.cancel(true);
            bindingFailed(bindGeneration, "IDENTITY_TIMEOUT");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (identity != null) identity.cancel(true);
            bindingFailed(bindGeneration, "IDENTITY_INTERRUPTED");
        } catch (ExecutionException | IOException | RuntimeException e) {
            if (identity != null) identity.cancel(true);
            bindingFailed(bindGeneration, "IDENTITY_REJECTED");
        }
    }

    private void onServiceDisconnected(int bindGeneration) {
        synchronized (lock) {
            if (generation != bindGeneration) return;
        }
        unbindInternal(false);
        setState(State.OFFLINE, "SERVICE_DISCONNECTED");
    }

    private void onBinderReceived() {
        if (!isStarted()) return;
        if (!shizukuShellAvailable()) {
            setState(State.OFFLINE, "SHIZUKU_NOT_SHELL");
            return;
        }
        synchronized (lock) {
            if (probe != null) return;
        }
        setState(State.LOCAL, "SHIZUKU_AVAILABLE");
    }

    private void onBinderDead() {
        if (!isStarted()) return;
        unbindInternal(false);
        setState(State.OFFLINE, "SHIZUKU_BINDER_DEAD");
    }

    private void onPermissionResult(int requestCode, int grantResult) {
        if (requestCode != PERMISSION_REQUEST) return;
        synchronized (lock) {
            if (!started || closed || !permissionRequested
                    || permissionGeneration != generation) return;
            permissionRequested = false;
        }
        if (grantResult != PackageManager.PERMISSION_GRANTED) {
            setState(State.DENIED, "PERMISSION_DENIED");
            return;
        }
        if (!shizukuShellAvailable()) {
            setState(State.OFFLINE, "SHIZUKU_NOT_SHELL");
            return;
        }
        bind();
    }

    private boolean shizukuShellAvailable() {
        try {
            return Shizuku.pingBinder() && Shizuku.getUid() == SHELL_UID
                    && Shizuku.getVersion() >= MIN_SERVER_API;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static SampleCodec.Sample parseIdentity(String raw) throws IOException {
        final SampleCodec.Sample sample;
        try {
            sample = SampleCodec.Sample.fromJson(raw);
        } catch (RuntimeException e) {
            throw new IOException("INVALID_IDENTITY", e);
        }
        if (sample.source() != SampleCodec.Source.SHIZUKU_SHELL
                || sample.session() != 0 || sample.seq() != 0)
            throw new IOException("UNBOUND_IDENTITY");
        SampleCodec.Field uid = sample.fields().get("process_uid");
        if (uid == null || uid.status() != SampleStatus.OK
                || !Integer.toString(SHELL_UID).equals(uid.value()))
            throw new IOException("WRONG_SERVICE_UID");
        SampleCodec.Field build = sample.fields().get("build_hash");
        if (!validHash(build) || !DeviceReader.buildHash().equals(build.value()))
            throw new IOException("WRONG_SERVICE_BUILD");
        SampleCodec.Field boot = sample.fields().get("boot_hash");
        if (!validHash(boot)) throw new IOException("UNKNOWN_SERVICE_BOOT");
        BootBinding localBoot = BootBinding.current();
        if (localBoot.storageHash() == null || !localBoot.sameHash(boot.value()))
            throw new IOException("SERVICE_BOOT_MISMATCH");
        SampleCodec.Field cap = sample.fields().get("cap_eff");
        if (cap == null || cap.status() != SampleStatus.OK || cap.value() == null
                || !CAP_EFF.matcher(cap.value()).matches())
            throw new IOException("INVALID_SERVICE_CAPABILITY");
        MemoryFacts.Capability inspected = MemoryFacts.inspect(cap.value());
        // Capability metadata is checked for consistency only. CAP_SYS_ADMIN is never
        // interpreted as permission to write or as authorization for this read-only service.
        if (inspected == MemoryFacts.Capability.UNKNOWN || cap.capability() != inspected)
            throw new IOException("INVALID_SERVICE_CAPABILITY");
        return sample;
    }

    private static boolean validHash(SampleCodec.Field field) {
        return field != null && field.status() == SampleStatus.OK && field.value() != null
                && HASH.matcher(field.value()).matches();
    }

    private void ensureCurrent(IReadProbe expected, int expectedGeneration) throws IOException {
        synchronized (lock) {
            if (!started || closed || generation != expectedGeneration || probe != expected
                    || !bound || state != State.CONNECTED)
                throw new IOException("STALE_BINDER_RESULT");
        }
    }

    private void ensureBindGeneration(int expectedGeneration) throws IOException {
        synchronized (lock) {
            if (!started || closed || generation != expectedGeneration || !bindRequested)
                throw new IOException("STALE_BIND_RESULT");
        }
    }

    private void bindingFailed(int bindGeneration, String detail) {
        synchronized (lock) {
            if (generation != bindGeneration) return;
        }
        unbindInternal(false);
        setState(State.ERROR, detail);
    }

    private boolean unbindInternal(boolean notify) {
        final Shizuku.UserServiceArgs oldArgs;
        final ServiceConnection oldConnection;
        synchronized (lock) {
            generation++;
            probe = null;
            bound = false;
            bindRequested = false;
            oldArgs = args;
            oldConnection = connection;
            args = null;
            connection = null;
        }
        boolean success = true;
        if (oldArgs != null && oldConnection != null) {
            try {
                // Disconnect only this app's connection. remove=false also clears the
                // Shizuku connection cache; remove=true would kill the remote service and
                // leave stale local callback state behind.
                Shizuku.unbindUserService(oldArgs, oldConnection, false);
            } catch (RuntimeException e) {
                success = false;
            }
        }
        if (notify) setState(success ? State.LOCAL : State.ERROR,
                success ? "DISCONNECTED" : "UNBIND_FAILED");
        return success;
    }

    private boolean isStarted() {
        synchronized (lock) { return started && !closed; }
    }

    private void removeBinderReceivedListener() {
        try {
            Shizuku.removeBinderReceivedListener(binderReceived);
        } catch (RuntimeException ignored) {
            // Generation invalidation still prevents stale UI updates.
        }
    }

    private void removeBinderDeadListener() {
        try {
            Shizuku.removeBinderDeadListener(binderDead);
        } catch (RuntimeException ignored) {
            // Continue with the remaining listener removals.
        }
    }

    private void removePermissionResultListener() {
        try {
            Shizuku.removeRequestPermissionResultListener(permissionResult);
        } catch (RuntimeException ignored) {
            // Continue with unbind and worker shutdown.
        }
    }

    private void setState(State newState, String detail) {
        state = newState;
        try {
            listener.onState(newState, detail);
        } catch (RuntimeException ignored) {
            // A failed UI callback must not corrupt the Binder state machine.
        }
    }
}
