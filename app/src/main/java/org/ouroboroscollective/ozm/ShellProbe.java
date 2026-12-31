package org.ouroboroscollective.ozm;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.system.ErrnoException;
import android.system.Os;

import org.ouroboroscollective.ozm.core.SampleStatus;

import java.util.concurrent.atomic.AtomicBoolean;

/** Small read-only UserService implementation loaded by Shizuku. */
public final class ShellProbe extends IReadProbe.Stub {
    private final int allowedUid;
    private final AtomicBoolean destroyed = new AtomicBoolean();

    public ShellProbe(Context context) throws PackageManager.NameNotFoundException {
        if (context == null) throw new SecurityException("NO_CONTEXT");
        allowedUid = context.getPackageManager()
                .getPackageUid(BuildConfig.APPLICATION_ID, 0);
        if (allowedUid < 10000) throw new SecurityException("BAD_OWNER");
    }

    @Override public String readIdentity() {
        guard();
        try {
            return encode(DeviceReader.captureShellIdentity(), true);
        } catch (SecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            return error();
        }
    }

    @Override public String readMemory() {
        guard();
        try {
            return encode(DeviceReader.captureShellMemory(), false);
        } catch (SecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            return error();
        }
    }

    @Override public String readZram() {
        guard();
        try {
            return encode(DeviceReader.captureShellZram(), false);
        } catch (SecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            return error();
        }
    }

    /** Reserved Shizuku transaction (16777114 in AIDL). Only owner or shell may stop it. */
    @Override public void destroy() {
        int caller = Binder.getCallingUid();
        if (caller != allowedUid && caller != 2000)
            throw new SecurityException("WRONG_CALLER");
        try {
            if (Os.getuid() != 2000) throw new SecurityException("WRONG_UID");
        } catch (ErrnoException e) {
            throw new SecurityException("UID_ERROR", e);
        }
        if (destroyed.compareAndSet(false, true)) System.exit(0);
    }

    private void guard() {
        if (destroyed.get()) throw new SecurityException("DESTROYED");
        try {
            if (Os.getuid() != 2000 || Binder.getCallingUid() != allowedUid)
                throw new SecurityException("WRONG_CALLER");
        } catch (ErrnoException e) {
            throw new SecurityException("UID_ERROR", e);
        }
    }

    private static String encode(SampleCodec.Sample sample, boolean requireIdentity) {
        if (sample == null || sample.source() != SampleCodec.Source.SHIZUKU_SHELL
                || sample.session() != 0 || sample.seq() != 0)
            throw new SecurityException("BAD_PROTOCOL");
        if (requireIdentity) {
            SampleCodec.Field uid = sample.fields().get("process_uid");
            if (uid == null || uid.status() != SampleStatus.OK
                    || !"2000".equals(uid.value()))
                throw new SecurityException("WRONG_UID");
        }
        String encoded = sample.toJson(true);
        if (encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                > SampleCodec.MAX_JSON_BYTES)
            throw new SecurityException("OVERSIZE");
        return encoded;
    }

    private static String error() {
        String encoded = DeviceReader.shellError().toJson(true);
        if (encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                > SampleCodec.MAX_JSON_BYTES)
            throw new SecurityException("OVERSIZE");
        return encoded;
    }
}
