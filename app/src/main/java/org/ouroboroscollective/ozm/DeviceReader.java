package org.ouroboroscollective.ozm;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;

import org.ouroboroscollective.ozm.core.MemoryFacts;
import org.ouroboroscollective.ozm.core.Psi;
import org.ouroboroscollective.ozm.core.SampleStatus;
import org.ouroboroscollective.ozm.core.SwapAreas;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Fixed-path, read-only Android and procfs adapter. No command or path is caller supplied. */
public final class DeviceReader {
    public static final String KNOWN_MODEL = "TB336FU";
    public static final String KNOWN_BUILD =
            "TB336FU_ROW_OPEN_USER_M1317.3_W_ZUI_17.5.10.271_ST_260616";
    private static final int MAX_SWAP_AREAS = 4;
    private static final Pattern UNSIGNED = Pattern.compile("[0-9]{1,19}");
    private static final Pattern SAFE_TEXT = Pattern.compile(
            "[A-Za-z0-9_.:,+%\\- ]{1,150}");
    private static final Pattern SAFE_IDENTITY = Pattern.compile(
            "[A-Za-z0-9_.:-]{1,150}");
    private static final Pattern DEVICE_PATH = Pattern.compile(
            "/dev/[-A-Za-z0-9_./]+");

    private enum Property {
        SDK("ro.build.version.sdk"),
        TYPE("ro.build.type"),
        DEBUGGABLE("ro.debuggable"),
        SECURE("ro.secure"),
        ADBD("init.svc.adbd"),
        FLASH_LOCKED("ro.boot.flash.locked"),
        VERIFIED_BOOT("ro.boot.verifiedbootstate"),
        MMD("mmd.enabled_aconfig"),
        WB_ENABLED("persist.sys.zram_wb_enabled"),
        WB_LIST("persist.sys.zram_wb_list"),
        WB_SIZE("persist.sys.zram_wb_size");

        private final String key;
        Property(String key) { this.key = key; }
    }

    private DeviceReader() {}

    public static ActivityManager.MemoryInfo local(Context context) {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        if (manager == null) throw new IllegalStateException("NO_MANAGER");
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        return info;
    }

    /** Complete local view. The context is required only for ActivityManager.MemoryInfo. */
    public static SampleCodec.Sample capture(Context context, long session, long seq) {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        putIdentity(fields);
        if (context != null) {
            try {
                ActivityManager.MemoryInfo info = local(context);
                putNonNegativeLong(fields, "advertised_mem", info.advertisedMem, "BYTES", "TOTAL");
                putNonNegativeLong(fields, "total_mem", info.totalMem, "BYTES", "TOTAL");
                putNonNegativeLong(fields, "available_mem", info.availMem, "BYTES", "TOTAL");
                putNonNegativeLong(fields, "memory_threshold", info.threshold, "BYTES", "TOTAL");
                fields.put("low_memory", SampleCodec.Field.ok(
                        Boolean.toString(info.lowMemory), "RAW", "TOTAL"));
            } catch (RuntimeException e) {
                // ActivityManager is only one source. A framework failure must not hide
                // independent procfs results or turn missing values into zero.
                SampleStatus status = e instanceof SecurityException
                        ? SampleStatus.DENIED : SampleStatus.IO_ERROR;
                putError(fields, "advertised_mem", status, "BYTES", "TOTAL");
                putError(fields, "total_mem", status, "BYTES", "TOTAL");
                putError(fields, "available_mem", status, "BYTES", "TOTAL");
                putError(fields, "memory_threshold", status, "BYTES", "TOTAL");
                putError(fields, "low_memory", status, "RAW", "TOTAL");
            }
        }
        readMemory(fields);
        readSwaps(fields);
        readPsi(fields);
        readZram(fields);
        for (Property property : Property.values()) putProperty(fields, property);
        putResult(fields, "zram_enabled_setting", settingsGet(), "RAW", "FACTORY");
        fields.put("writes", SampleCodec.Field.ok("false", "RAW", "TOTAL"));
        return new SampleCodec.Sample(session, seq, SampleCodec.Source.APP,
                buildProfile(), SystemClock.elapsedRealtimeNanos(), fields);
    }

    /** Shell identity view; the caller must still verify UID 2000 and the caller UID. */
    public static SampleCodec.Sample captureShellIdentity() {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        putIdentity(fields);
        fields.put("writes", SampleCodec.Field.ok("false", "RAW", "TOTAL"));
        return shellSample(fields);
    }

    /** Shell memory view; swap paths never enter this object. */
    public static SampleCodec.Sample captureShellMemory() {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        readMemory(fields);
        readSwaps(fields);
        readPsi(fields);
        return shellSample(fields);
    }

    /** Shell zRAM view; backing device names are replaced by state identifiers. */
    public static SampleCodec.Sample captureShellZram() {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        readZram(fields);
        return shellSample(fields);
    }

    /** A small, honest error payload for a failed shell view, never a replacement value. */
    public static SampleCodec.Sample shellError() {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        fields.put("probe", SampleCodec.Field.error(
                SampleStatus.IO_ERROR, "RAW", "TOTAL"));
        return shellSample(fields);
    }

    private static SampleCodec.Sample shellSample(Map<String, SampleCodec.Field> fields) {
        return new SampleCodec.Sample(0, 0, SampleCodec.Source.SHIZUKU_SHELL,
                buildProfile(), SystemClock.elapsedRealtimeNanos(), fields);
    }

    private static void putIdentity(Map<String, SampleCodec.Field> fields) {
        fields.put("build_profile", SampleCodec.Field.ok(
                buildProfile(), "RAW", "IDENTITY"));
        fields.put("build_hash", SampleCodec.Field.ok(
                buildHash(), "RAW", "IDENTITY"));
        BootBinding boot = BootBinding.current();
        if (boot.storageHash() == null) {
            fields.put("boot_hash", SampleCodec.Field.error(
                    SampleStatus.NOT_FOUND, "RAW", "IDENTITY"));
        } else {
            fields.put("boot_hash", SampleCodec.Field.ok(
                    boot.storageHash(), "RAW", "IDENTITY"));
        }
        fields.put("device_model", SampleCodec.Field.ok(
                KNOWN_MODEL.equals(Build.MODEL) ? KNOWN_MODEL : "UNVERIFIED_MODEL",
                "RAW", "IDENTITY"));
        fields.put("device_sdk", SampleCodec.Field.ok(
                Integer.toString(Build.VERSION.SDK_INT), "RAW", "IDENTITY"));
        fields.put("app_version", SampleCodec.Field.ok(
                safeVersion(BuildConfig.VERSION_NAME), "RAW", "IDENTITY"));
        try {
            fields.put("process_uid", SampleCodec.Field.ok(
                    Integer.toString(Os.getuid()), "RAW", "IDENTITY"));
        } catch (ErrnoException e) {
            fields.put("process_uid", SampleCodec.Field.error(
                    SampleStatus.IO_ERROR, "RAW", "IDENTITY"));
        }
        NodeReader.Result status = NodeReader.read(NodeReader.Node.SELF_STATUS);
        if (status.status() != SampleStatus.OK) {
            putResult(fields, "cap_eff", status, "RAW", "IDENTITY");
        } else {
            try {
                String cap = statusLine(status.value(), "CapEff");
                if (cap == null || !cap.matches("[A-Fa-f0-9]{1,16}"))
                    throw new IllegalArgumentException("CapEff");
                fields.put("cap_eff", SampleCodec.Field.identity(cap, "RAW", "IDENTITY",
                        MemoryFacts.inspect(cap)));
            } catch (IllegalArgumentException e) {
                fields.put("cap_eff", SampleCodec.Field.error(
                        SampleStatus.INVALID, "RAW", "IDENTITY"));
            }
        }
        NodeReader.Result selinux = NodeReader.read(NodeReader.Node.SELINUX);
        if (selinux.status() == SampleStatus.OK) {
            String value = selinux.value().trim();
            if (SAFE_IDENTITY.matcher(value).matches() && !value.contains(".."))
                fields.put("selinux", SampleCodec.Field.ok(value, "RAW", "IDENTITY"));
            else
                fields.put("selinux", SampleCodec.Field.error(
                        SampleStatus.INVALID, "RAW", "IDENTITY"));
        } else {
            putResult(fields, "selinux", selinux, "RAW", "IDENTITY");
        }
    }

    private static void readMemory(Map<String, SampleCodec.Field> fields) {
        NodeReader.Result result = NodeReader.read(NodeReader.Node.MEMINFO);
        if (result.status() != SampleStatus.OK) {
            putResult(fields, "meminfo", result, "BYTES", "TOTAL");
            return;
        }
        try {
            MemoryFacts.Snapshot value = MemoryFacts.parseMeminfo(result.value());
            putLong(fields, "ram_total", value.ramBytes(), "BYTES", "TOTAL");
            putLong(fields, "ram_available", value.availableBytes(), "BYTES", "TOTAL");
            putLong(fields, "swap_total", value.swapBytes(), "BYTES", "TOTAL");
            putLong(fields, "swap_free", value.freeSwapBytes(), "BYTES", "TOTAL");
            putLong(fields, "swap_used", value.usedSwapBytes(), "BYTES", "TOTAL");
        } catch (IllegalArgumentException | ArithmeticException e) {
            fields.put("meminfo", SampleCodec.Field.error(
                    SampleStatus.INVALID, "BYTES", "TOTAL"));
        }
    }

    private static void readSwaps(Map<String, SampleCodec.Field> fields) {
        NodeReader.Result result = NodeReader.read(NodeReader.Node.SWAPS);
        if (result.status() != SampleStatus.OK) {
            putResult(fields, "swap_areas", result, "KIB", "SWAP_AREA");
            return;
        }
        Map<String, SampleCodec.Field> parsed = new HashMap<>();
        try {
            List<SwapAreas.Area> areas = SwapAreas.parse(result.value());
            if (areas.size() > MAX_SWAP_AREAS) throw new IllegalArgumentException("Too many areas");
            parsed.put("swap_area_count", SampleCodec.Field.ok(
                    Integer.toString(areas.size()), "RAW", "SWAP_AREA"));
            for (SwapAreas.Area area : areas) {
                String prefix = "swap_area_" + area.index();
                putLong(parsed, prefix + "_size", area.sizeKiB(), "KIB", "SWAP_AREA");
                putLong(parsed, prefix + "_used", area.usedKiB(), "KIB", "SWAP_AREA");
                putLong(parsed, prefix + "_priority", area.priority(), "RAW", "SWAP_AREA");
                parsed.put(prefix + "_kind", SampleCodec.Field.ok(
                        area.kind().name(), "RAW", "SWAP_AREA"));
                parsed.put(prefix + "_zram", SampleCodec.Field.ok(
                        Boolean.toString(area.zram()), "RAW", "SWAP_AREA"));
            }
            fields.putAll(parsed);
        } catch (IllegalArgumentException e) {
            fields.keySet().removeIf(key -> key.startsWith("swap_area_"));
            fields.put("swap_areas", SampleCodec.Field.error(
                    SampleStatus.INVALID, "KIB", "SWAP_AREA"));
        }
    }

    private static void readPsi(Map<String, SampleCodec.Field> fields) {
        NodeReader.Result result = NodeReader.read(NodeReader.Node.PSI);
        if (result.status() != SampleStatus.OK) {
            putResult(fields, "psi", result, "MICROSECONDS", "PSI");
            return;
        }
        try {
            Psi.Snapshot value = Psi.parse(result.value());
            putNullableLong(fields, "psi_some_total", value.someTotalMicros(),
                    "MICROSECONDS", "PSI");
            putNullableLong(fields, "psi_full_total", value.fullTotalMicros(),
                    "MICROSECONDS", "PSI");
        } catch (IllegalArgumentException e) {
            fields.put("psi", SampleCodec.Field.error(
                    SampleStatus.INVALID, "MICROSECONDS", "PSI"));
        }
    }

    private static void readZram(Map<String, SampleCodec.Field> fields) {
        NodeReader.Result disk = NodeReader.read(NodeReader.Node.ZRAM_DISKSIZE);
        if (disk.status() == SampleStatus.OK) {
            try {
                long value = unsigned(disk.value().trim());
                if (value <= 0) throw new IllegalArgumentException("zero disksize");
                putLong(fields, "zram0_disksize", value, "BYTES", "ZRAM0");
            } catch (IllegalArgumentException e) {
                fields.put("zram0_disksize", SampleCodec.Field.error(
                        SampleStatus.INVALID, "BYTES", "ZRAM0"));
            }
        } else {
            putResult(fields, "zram0_disksize", disk, "BYTES", "ZRAM0");
        }
        readStats(fields, "zram0_mm_stat", NodeReader.Node.ZRAM_MM_STAT, 3);
        // Linux 5.15 bd_stat starts with bd_count, bd_reads, bd_writes (4-KiB units).
        readStats(fields, "zram0_bd_stat", NodeReader.Node.ZRAM_BD_STAT, 3);
        NodeReader.Result backing = NodeReader.read(NodeReader.Node.ZRAM_BACKING_DEV);
        if (backing.status() != SampleStatus.OK) {
            putResult(fields, "zram0_backing_dev", backing, "RAW", "ZRAM0");
            return;
        }
        String value = backing.value().trim();
        if (value.equals("none") || value.equals("null") || value.equals("(none)")) {
            fields.put("zram0_backing_dev", SampleCodec.Field.ok(
                    "NONE_REPORTED", "RAW", "ZRAM0"));
        } else if (DEVICE_PATH.matcher(value).matches()) {
            fields.put("zram0_backing_dev", SampleCodec.Field.ok(
                    "DEVICE_REPORTED_PATH_REDACTED", "RAW", "ZRAM0"));
        } else {
            fields.put("zram0_backing_dev", SampleCodec.Field.error(
                    SampleStatus.INVALID, "RAW", "ZRAM0"));
        }
    }

    private static void readStats(Map<String, SampleCodec.Field> fields, String name,
                                  NodeReader.Node node, int standardCount) {
        NodeReader.Result result = NodeReader.read(node);
        if (result.status() != SampleStatus.OK) {
            putResult(fields, name, result, "RAW", "ZRAM0");
            return;
        }
        try {
            String[] values = result.value().trim().split("\\s+");
            if (values.length < standardCount || values.length > 64)
                throw new IllegalArgumentException("stat count");
            StringBuilder standard = new StringBuilder();
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < values.length; i++) {
                if (!UNSIGNED.matcher(values[i]).matches()) throw new IllegalArgumentException();
                unsigned(values[i]);
                if (i > 0) all.append(',');
                all.append(values[i]);
                if (i < standardCount) {
                    if (i > 0) standard.append(',');
                    standard.append(values[i]);
                }
            }
            fields.put(name, SampleCodec.Field.ok(standard.toString(), "RAW", "ZRAM0"));
            if (values.length > standardCount) {
                if (all.length() <= 256)
                    fields.put(name + "_extended", SampleCodec.Field.ok(
                            all.toString(), "RAW", "ZRAM0"));
                else
                    fields.put(name + "_extended", SampleCodec.Field.error(
                            SampleStatus.OVERSIZE, "RAW", "ZRAM0"));
                fields.put(name + "_format", SampleCodec.Field.ok(
                        "EXTENDED_RAW_" + values.length, "RAW", "ZRAM0"));
            }
        } catch (IllegalArgumentException e) {
            fields.put(name, SampleCodec.Field.error(SampleStatus.INVALID, "RAW", "ZRAM0"));
        }
    }

    private static void putProperty(Map<String, SampleCodec.Field> fields, Property property) {
        String name = "property_" + property.key.replace('.', '_');
        NodeReader.Result result = getprop(property);
        if (property == Property.WB_LIST && result.status() == SampleStatus.OK) {
            String value = result.value();
            // The writeback list is a small numeric selection, never a device path.
            if (value.matches("[0-9_,-]{1,100}"))
                fields.put(name, SampleCodec.Field.ok(value, "RAW", "FACTORY"));
            else
                fields.put(name, SampleCodec.Field.error(
                        SampleStatus.INVALID, "RAW", "FACTORY"));
            return;
        }
        putResult(fields, name, result, "RAW", "FACTORY");
    }

    private static NodeReader.Result getprop(Property property) {
        return run(List.of("/system/bin/getprop", property.key));
    }

    private static NodeReader.Result settingsGet() {
        NodeReader.Result result = run(List.of("/system/bin/settings", "get", "global", "zram_enabled"));
        if (result.status() == SampleStatus.OK
                && ("null".equals(result.value()) || "UNSET".equals(result.value())))
            return NodeReader.Result.error(SampleStatus.NOT_FOUND);
        return result;
    }

    private static NodeReader.Result run(List<String> command) {
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return NodeReader.Result.error(SampleStatus.TIMEOUT);
            }
            final byte[] output;
            try (InputStream input = process.getInputStream()) {
                output = input.readNBytes(257);
            }
            if (output.length > 256) return NodeReader.Result.error(SampleStatus.OVERSIZE);
            if (process.exitValue() != 0)
                return NodeReader.Result.error(SampleStatus.COMMAND_ERROR);
            final String value;
            try {
                value = StandardCharsets.US_ASCII.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(output)).toString().trim();
            } catch (CharacterCodingException e) {
                return NodeReader.Result.error(SampleStatus.INVALID);
            }
            if (value.isEmpty()) return NodeReader.Result.error(SampleStatus.EMPTY);
            if (!SAFE_TEXT.matcher(value).matches())
                return NodeReader.Result.error(SampleStatus.INVALID);
            return new NodeReader.Result(SampleStatus.OK, value);
        } catch (IOException e) {
            return NodeReader.Result.error(SampleStatus.IO_ERROR);
        } catch (SecurityException e) {
            return NodeReader.Result.error(SampleStatus.DENIED);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return NodeReader.Result.error(SampleStatus.IO_ERROR);
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    private static long unsigned(String value) {
        if (!UNSIGNED.matcher(value).matches()) throw new IllegalArgumentException("number");
        long parsed = Long.parseLong(value);
        if (parsed < 0) throw new IllegalArgumentException("number");
        return parsed;
    }

    private static String statusLine(String raw, String name) {
        String found = null;
        for (String line : raw.split("\\n")) {
            int colon = line.indexOf(':');
            if (colon <= 0 || !line.substring(0, colon).equals(name)) continue;
            if (found != null) throw new IllegalArgumentException("duplicate status");
            found = line.substring(colon + 1).trim();
        }
        return found;
    }

    private static String buildProfile() {
        return KNOWN_MODEL.equals(Build.MODEL) && Build.VERSION.SDK_INT == 36
                && KNOWN_BUILD.equals(Build.DISPLAY) && "user".equals(Build.TYPE)
                ? "KNOWN_BUILD" : "UNVERIFIED_BUILD";
    }

    public static String buildHash() {
        String input = String.valueOf(Build.MODEL) + "|" + Build.VERSION.SDK_INT
                + "|" + String.valueOf(Build.DISPLAY) + "|" + String.valueOf(Build.TYPE);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(64);
            for (byte b : digest) out.append(String.format("%02x", b & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String safeVersion(String value) {
        if (value == null || value.isBlank()) return "UNKNOWN";
        return SAFE_IDENTITY.matcher(value).matches() && !value.contains("..")
                ? value : "UNKNOWN";
    }

    private static void putError(Map<String, SampleCodec.Field> fields, String name,
                                 SampleStatus status, String unit, String scope) {
        fields.put(name, SampleCodec.Field.error(status, unit, scope));
    }

    private static void putResult(Map<String, SampleCodec.Field> fields, String name,
                                  NodeReader.Result result, String unit, String scope) {
        if (result.status() == SampleStatus.OK) {
            try {
                fields.put(name, SampleCodec.Field.ok(result.value(), unit, scope));
            } catch (IllegalArgumentException e) {
                fields.put(name, SampleCodec.Field.error(
                        SampleStatus.INVALID, unit, scope));
            }
        } else {
            fields.put(name, SampleCodec.Field.error(result.status(), unit, scope));
        }
    }

    private static void putNonNegativeLong(Map<String, SampleCodec.Field> fields, String name,
                                           long value, String unit, String scope) {
        if (value < 0) putError(fields, name, SampleStatus.INVALID, unit, scope);
        else putLong(fields, name, value, unit, scope);
    }

    private static void putLong(Map<String, SampleCodec.Field> fields, String name,
                                long value, String unit, String scope) {
        fields.put(name, SampleCodec.Field.ok(Long.toString(value), unit, scope));
    }

    private static void putNullableLong(Map<String, SampleCodec.Field> fields, String name,
                                        Long value, String unit, String scope) {
        if (value == null) fields.put(name, SampleCodec.Field.error(SampleStatus.NOT_FOUND,
                unit, scope));
        else putLong(fields, name, value, unit, scope);
    }
}
