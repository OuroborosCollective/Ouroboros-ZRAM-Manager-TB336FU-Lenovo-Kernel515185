package org.ouroboroscollective.ozm;

import org.json.JSONException;
import org.json.JSONObject;
import org.ouroboroscollective.ozm.core.MemoryFacts;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Strict, redacted JSON schema 1 shared by local, binder, storage and export paths. */
public final class SampleCodec {
    public static final int SCHEMA = 1;
    public static final int MAX_JSON_BYTES = 32 * 1024;
    private static final Set<String> TOP_LEVEL = Set.of(
            "schema", "source", "build", "session", "seq", "timeNanos", "fields");
    private static final Set<String> FIELD_BASE = Set.of(
            "status", "unit", "scope", "capability");
    private static final Set<String> UNITS = Set.of(
            "BYTES", "KIB", "MICROSECONDS", "RAW");
    private static final Set<String> SCOPES = Set.of(
            "TOTAL", "ZRAM0", "SWAP_AREA", "FACTORY", "IDENTITY", "PSI");
    private static final Set<String> FIELD_NAMES = Set.of(
            "build_profile", "build_hash", "boot_hash", "device_model", "device_sdk",
            "app_version", "process_uid", "cap_eff", "selinux",
            "advertised_mem", "total_mem", "available_mem", "memory_threshold", "low_memory",
            "ram_total", "ram_available", "swap_total", "swap_free", "swap_used", "meminfo",
            "swap_areas", "swap_area_count",
            "psi", "psi_some_total", "psi_full_total",
            "zram0_disksize", "zram0_mm_stat", "zram0_mm_stat_extended",
            "zram0_mm_stat_format", "zram0_bd_stat", "zram0_bd_stat_extended",
            "zram0_bd_stat_format", "zram0_backing_dev",
            "property_ro_build_version_sdk", "property_ro_build_type",
            "property_ro_debuggable", "property_ro_secure", "property_init_svc_adbd",
            "property_ro_boot_flash_locked", "property_ro_boot_verifiedbootstate",
            "property_mmd_enabled_aconfig", "property_persist_sys_zram_wb_enabled",
            "property_persist_sys_zram_wb_list", "property_persist_sys_zram_wb_size",
            "zram_enabled_setting", "writes", "probe");
    private static final Pattern SWAP_AREA_FIELD = Pattern.compile(
            "swap_area_[0-3]_(size|used|priority|kind|zram)");
    private static final Set<String> INTERNAL_FIELDS = Set.of("boot_hash");
    private static final Pattern SAFE_BUILD = Pattern.compile(
            "[A-Za-z0-9_.:+\\- ]{1,200}");
    private static final Pattern SAFE_VALUE = Pattern.compile(
            "[A-Za-z0-9_.:,+%\\- ]{1,256}");
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    private SampleCodec() {}

    public enum Source { APP, SHIZUKU_SHELL, ADB_READ_ONLY, HISTORICAL_REPORT }

    public record Field(SampleStatus status, String value, String unit, String scope,
                        MemoryFacts.Capability capability) {
        public Field {
            if (status == null || unit == null || scope == null || capability == null
                    || !UNITS.contains(unit) || !SCOPES.contains(scope))
                throw new IllegalArgumentException("Invalid field metadata");
            if (status == SampleStatus.OK) {
                if (value == null || !SAFE_VALUE.matcher(value).matches()
                        || value.contains(".."))
                    throw new IllegalArgumentException("Unsafe field value");
            } else if (value != null) {
                throw new IllegalArgumentException("Error field carries a value");
            }
        }

        public static Field ok(String value, String unit, String scope) {
            return new Field(SampleStatus.OK, value, unit, scope,
                    MemoryFacts.Capability.UNKNOWN);
        }

        public static Field error(SampleStatus status, String unit, String scope) {
            if (status == null || status == SampleStatus.OK)
                throw new IllegalArgumentException("Error status required");
            return new Field(status, null, unit, scope, MemoryFacts.Capability.UNKNOWN);
        }

        public static Field identity(String value, String unit, String scope,
                                     MemoryFacts.Capability capability) {
            return new Field(SampleStatus.OK, value, unit, scope, capability);
        }

        private JSONObject toJson() throws JSONException {
            JSONObject object = new JSONObject();
            object.put("status", status.name());
            object.put("unit", unit);
            object.put("scope", scope);
            object.put("capability", capability.name());
            if (status == SampleStatus.OK) object.put("value", value);
            return object;
        }

        private static Field fromJson(JSONObject object) throws JSONException {
            SampleStatus status = SampleStatus.valueOf(object.getString("status"));
            Set<String> expected = new HashSet<>(FIELD_BASE);
            if (status == SampleStatus.OK) expected.add("value");
            if (!JsonKeys.of(object).equals(expected))
                throw new IllegalArgumentException("Unknown field key");
            String value = null;
            if (status == SampleStatus.OK) {
                Object raw = object.get("value");
                if (!(raw instanceof String)) throw new IllegalArgumentException("Value type");
                value = (String) raw;
            }
            return new Field(status, value, object.getString("unit"),
                    object.getString("scope"),
                    MemoryFacts.Capability.valueOf(object.getString("capability")));
        }
    }

    public record Sample(long session, long seq, Source source, String build,
                         long timeNanos, Map<String, Field> fields) {
        public Sample {
            if (session < 0 || seq < 0 || timeNanos < 0 || source == null || build == null
                    || !SAFE_BUILD.matcher(build).matches() || build.contains("..")
                    || fields == null || fields.size() > 64)
                throw new IllegalArgumentException("Invalid sample");
            fields = Map.copyOf(fields);
            for (String key : fields.keySet()) {
                if (!isAllowedField(key) || fields.get(key) == null)
                    throw new IllegalArgumentException("Invalid field name");
            }
        }

        /** Serializes for Binder or private state, including the non-exported boot hash. */
        public String toJson() {
            return toJson(true);
        }

        /**
         * Serializes a sample for storage/export. Internal boot identity is never written.
         * The caller stores the boot binding separately only when it is needed privately.
         */
        public String toJson(boolean includeInternalFields) {
            try {
                JSONObject object = new JSONObject();
                object.put("schema", SCHEMA);
                object.put("source", source.name());
                object.put("build", build);
                object.put("session", session);
                object.put("seq", seq);
                object.put("timeNanos", timeNanos);
                JSONObject fieldsObject = new JSONObject();
                for (Map.Entry<String, Field> entry : fields.entrySet()) {
                    if (!includeInternalFields && INTERNAL_FIELDS.contains(entry.getKey())) continue;
                    fieldsObject.put(entry.getKey(), entry.getValue().toJson());
                }
                object.put("fields", fieldsObject);
                String encoded = object.toString();
                if (encoded.getBytes(StandardCharsets.UTF_8).length > MAX_JSON_BYTES)
                    throw new IllegalArgumentException("Oversize sample");
                return encoded;
            } catch (JSONException e) {
                throw new IllegalArgumentException("JSON encoding failed", e);
            }
        }

        public static Sample fromJson(String raw) {
            if (raw == null || raw.getBytes(StandardCharsets.UTF_8).length > MAX_JSON_BYTES)
                throw new IllegalArgumentException("No bounded JSON sample");
            try {
                JSONObject object = new JSONObject(raw);
                if (!JsonKeys.of(object).equals(TOP_LEVEL)
                        || integer(object, "schema") != SCHEMA)
                    throw new IllegalArgumentException("Unknown schema or key");
                Source source = Source.valueOf(object.getString("source"));
                String build = object.getString("build");
                long session = integer(object, "session");
                long seq = integer(object, "seq");
                long time = integer(object, "timeNanos");
                JSONObject fieldsObject = object.getJSONObject("fields");
                if (fieldsObject.length() > 64)
                    throw new IllegalArgumentException("Too many fields");
                Map<String, Field> fields = new java.util.HashMap<>();
                for (String key : JsonKeys.of(fieldsObject)) {
                    Object value = fieldsObject.get(key);
                    if (!(value instanceof JSONObject))
                        throw new IllegalArgumentException("Field type");
                    fields.put(key, Field.fromJson((JSONObject) value));
                }
                return new Sample(session, seq, source, build, time, fields);
            } catch (JSONException e) {
                throw new IllegalArgumentException("Invalid JSON sample", e);
            } catch (IllegalArgumentException e) {
                throw e;
            }
        }

        private static long integer(JSONObject object, String key) throws JSONException {
            Object value = object.get(key);
            if (!(value instanceof Integer) && !(value instanceof Long))
                throw new IllegalArgumentException("Expected integer " + key);
            return ((Number) value).longValue();
        }
    }

    /** Accept only an unbound shell payload and bind it to one host measurement. */
    public static Sample rebindShell(Sample raw, long session, long seq) {
        if (raw == null || raw.source() != Source.SHIZUKU_SHELL
                || raw.session() != 0 || raw.seq() != 0 || session <= 0 || seq <= 0)
            throw new IllegalArgumentException("Unbound shell payload required");
        return new Sample(session, seq, Source.SHIZUKU_SHELL,
                raw.build(), raw.timeNanos(), raw.fields());
    }

    /** Merge the three fixed shell views without accepting duplicate or stale fields. */
    public static Sample mergeShell(List<Sample> parts, long session, long seq) {
        if (parts == null || parts.size() != 3)
            throw new IllegalArgumentException("Shell view count");
        Map<String, Field> merged = new java.util.HashMap<>();
        String build = null;
        long firstTime = Long.MAX_VALUE;
        long lastTime = 0;
        for (Sample part : parts) {
            if (part == null || part.source() != Source.SHIZUKU_SHELL
                    || part.session() != 0 || part.seq() != 0)
                throw new IllegalArgumentException("Unbound shell view");
            if (build == null) build = part.build();
            else if (!build.equals(part.build()))
                throw new IllegalArgumentException("Mixed shell builds");
            for (String key : part.fields().keySet()) {
                if (merged.putIfAbsent(key, part.fields().get(key)) != null)
                    throw new IllegalArgumentException("Duplicate shell field");
            }
            firstTime = Math.min(firstTime, part.timeNanos());
            lastTime = Math.max(lastTime, part.timeNanos());
        }
        if (build == null || lastTime - firstTime > 3_000_000_000L)
            throw new IllegalArgumentException("Stale shell views");
        Sample raw = new Sample(0, 0, Source.SHIZUKU_SHELL, build, lastTime, merged);
        return rebindShell(raw, session, seq);
    }

    /** Only fields produced by the fixed adapters may cross a Binder or export boundary. */
    public static boolean isAllowedField(String name) {
        return name != null && (FIELD_NAMES.contains(name) || SWAP_AREA_FIELD.matcher(name).matches());
    }

    /**
     * Compares series identity without exporting either hash. A comparison needs a valid,
     * equal build hash and a valid, equal boot hash. Missing hashes and equal error states
     * are unknown bindings, never proof of comparability or a measured value.
     */
    public static boolean sameSeries(Sample first, Sample second) {
        return sameSeries(first, second, null, null);
    }

    /**
     * Binding-aware variant for a privately stored sample whose boot hash is held separately.
     * A present boot hash must still match; an absent hash is allowed only because both sides
     * have an explicit, identical, known BootBinding. Different or unknown bindings reject
     * the series.
     */
    public static boolean sameSeries(Sample first, Sample second,
                                     BootBinding firstBoot, BootBinding secondBoot) {
        return sameIdentity(first, second) && sameBoot(first, second, firstBoot, secondBoot);
    }

    /** Build and boot compatibility without requiring the same session or source. */
    public static boolean sameBuildAndBoot(Sample first, Sample second) {
        return sameBuildAndBoot(first, second, null, null);
    }

    public static boolean sameBuildAndBoot(Sample first, Sample second,
                                           BootBinding firstBoot, BootBinding secondBoot) {
        if (first == null || second == null || !first.build().equals(second.build())
                || !sameValidHash(first.fields().get("build_hash"),
                        second.fields().get("build_hash")))
            return false;
        return sameBoot(first, second, firstBoot, secondBoot);
    }

    private static boolean sameIdentity(Sample first, Sample second) {
        if (first == null || second == null || first.session() != second.session()
                || first.source() != second.source() || !first.build().equals(second.build()))
            return false;
        return sameValidHash(first.fields().get("build_hash"),
                second.fields().get("build_hash"));
    }

    private static boolean sameBoot(Sample first, Sample second,
                                    BootBinding firstBoot, BootBinding secondBoot) {
        if (firstBoot != null || secondBoot != null) {
            if (firstBoot == null || secondBoot == null || !firstBoot.same(secondBoot))
                return false;
            return bootFieldBound(first, firstBoot) && bootFieldBound(second, secondBoot);
        }
        return sameValidHash(first.fields().get("boot_hash"),
                second.fields().get("boot_hash"));
    }

    private static boolean bootFieldBound(Sample sample, BootBinding boot) {
        if (sample == null || boot == null || boot.storageHash() == null) return false;
        Field field = sample.fields().get("boot_hash");
        // Redacted private storage deliberately has no boot_hash field. The separately
        // persisted binding is the evidence in that case; a present field must agree.
        return field == null || (validHash(field) && boot.sameHash(field.value()));
    }

    private static boolean validHash(Field field) {
        return field != null && field.status() == SampleStatus.OK && field.value() != null
                && HASH.matcher(field.value()).matches();
    }

    private static boolean sameValidHash(Field first, Field second) {
        return validHash(first) && validHash(second) && first.value().equals(second.value());
    }

    /** True only for a live sample with both identity hashes and a matching private boot binding. */
    public static boolean hasLiveIdentity(Sample sample, BootBinding boot) {
        if (sample == null || boot == null || boot.storageHash() == null) return false;
        return validHash(sample.fields().get("build_hash"))
                && validHash(sample.fields().get("boot_hash"))
                && boot.sameHash(sample.fields().get("boot_hash").value());
    }

    /**
     * Validates a baseline plus additional samples. The baseline is not duplicated in the
     * additional list; additional samples must have strictly increasing sequence numbers.
     */
    public static void validateSeries(Sample baseline, List<Sample> samples) {
        validateSeries(baseline, samples, null);
    }

    /** Validates a series with an optional explicit boot binding for stored samples. */
    public static void validateSeries(Sample baseline, List<Sample> samples,
                                      BootBinding binding) {
        if (samples == null) throw new IllegalArgumentException("Samples required");
        if (binding != null && binding.storageHash() == null)
            throw new IllegalArgumentException("Unknown boot binding");
        if (baseline != null && (baseline.session() <= 0 || baseline.seq() <= 0))
            throw new IllegalArgumentException("Invalid baseline");
        if (baseline != null && binding != null && !bootFieldBound(baseline, binding))
            throw new IllegalArgumentException("Baseline boot mismatch");
        Sample reference = baseline;
        if (reference == null && !samples.isEmpty()) reference = samples.get(0);
        // Validate the reference itself as well as pairwise comparisons. Otherwise a
        // baseline-only export could bypass a missing or invalid identity hash.
        if (reference != null && !sameSeries(reference, reference, binding, binding))
            throw new IllegalArgumentException("Unknown series identity");
        Set<Long> sequences = new HashSet<>();
        if (baseline != null) sequences.add(baseline.seq());
        long previous = baseline == null ? -1 : baseline.seq();
        for (Sample sample : samples) {
            if (sample == null || sample.session() <= 0 || sample.seq() <= 0)
                throw new IllegalArgumentException("Invalid series sample");
            if (reference != null && !sameSeries(reference, sample, binding, binding))
                throw new IllegalArgumentException("Mixed series");
            if (!sequences.add(sample.seq()) || sample.seq() <= previous)
                throw new IllegalArgumentException("Duplicate or unordered series");
            previous = sample.seq();
        }
    }
}
