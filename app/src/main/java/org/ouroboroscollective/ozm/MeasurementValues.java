package org.ouroboroscollective.ozm;

import org.ouroboroscollective.ozm.core.MemoryFacts;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.io.IOException;
import java.util.regex.Pattern;

/** Strict extraction and binding-checked comparison of meminfo values. */
public final class MeasurementValues {
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    private MeasurementValues() {}

    public enum UsageReadback { UNKNOWN, UNCHANGED, INCREASED, REDUCED }

    /** Capacity and usage are deliberately separate results. A null delta means unknown. */
    public record Comparison(MemoryFacts.Readback capacity, UsageReadback usage,
                             Long usageDeltaBytes) {
        public Comparison {
            if (capacity == null || usage == null
                    || (usage == UsageReadback.UNKNOWN) != (usageDeltaBytes == null))
                throw new IllegalArgumentException("Invalid comparison");
        }
    }

    public static MemoryFacts.Snapshot snapshot(SampleCodec.Sample sample) throws IOException {
        if (sample == null) throw new IOException("NO_SAMPLE");
        long ram = requiredLong(sample, "ram_total");
        long available = requiredLong(sample, "ram_available");
        long swap = requiredLong(sample, "swap_total");
        long free = requiredLong(sample, "swap_free");
        try {
            return new MemoryFacts.Snapshot(ram, available, swap, free);
        } catch (IllegalArgumentException e) {
            throw new IOException("INVALID_SNAPSHOT", e);
        }
    }

    public static MemoryFacts.Readback compare(SampleCodec.Sample before,
                                                SampleCodec.Sample after,
                                                BootBinding beforeBoot, BootBinding afterBoot) {
        return compareDetailed(before, after, beforeBoot, afterBoot).capacity();
    }

    public static Comparison compareDetailed(SampleCodec.Sample before,
                                              SampleCodec.Sample after,
                                              BootBinding beforeBoot, BootBinding afterBoot) {
        if (!bound(before, after, beforeBoot, afterBoot)) return unknown();
        try {
            if (after.seq() <= before.seq() || after.timeNanos() < before.timeNanos())
                return unknown();
            MemoryFacts.Snapshot first = snapshot(before);
            MemoryFacts.Snapshot second = snapshot(after);
            if (first.ramBytes() != second.ramBytes()) return unknown();
            MemoryFacts.Readback capacity = MemoryFacts.compare(first, second, true);
            long delta = second.usedSwapBytes() - first.usedSwapBytes();
            UsageReadback usage = delta == 0 ? UsageReadback.UNCHANGED
                    : delta > 0 ? UsageReadback.INCREASED : UsageReadback.REDUCED;
            return new Comparison(capacity, usage, delta);
        } catch (IOException | RuntimeException e) {
            return unknown();
        }
    }

    private static Comparison unknown() {
        return new Comparison(MemoryFacts.Readback.UNKNOWN, UsageReadback.UNKNOWN, null);
    }

    private static boolean bound(SampleCodec.Sample before, SampleCodec.Sample after,
                                 BootBinding beforeBoot, BootBinding afterBoot) {
        if (before == null || after == null || before.session() <= 0 || after.session() <= 0
                || before.seq() <= 0 || after.seq() <= 0
                || beforeBoot == null || afterBoot == null || !beforeBoot.same(afterBoot))
            return false;
        // Stored samples intentionally omit boot_hash. The explicit, identical bindings are
        // then the binding evidence; every present live hash must still match them.
        return SampleCodec.sameSeries(before, after, beforeBoot, afterBoot)
                && sameBuildAndSource(before, after);
    }

    private static boolean sameBuildAndSource(SampleCodec.Sample a, SampleCodec.Sample b) {
        SampleCodec.Field hashA = a.fields().get("build_hash");
        SampleCodec.Field hashB = b.fields().get("build_hash");
        return hashA != null && hashB != null
                && hashA.status() == SampleStatus.OK && hashB.status() == SampleStatus.OK
                && hashA.value() != null && hashB.value() != null
                && HASH.matcher(hashA.value()).matches()
                && HASH.matcher(hashB.value()).matches()
                && hashA.value().equals(hashB.value());
    }

    private static long requiredLong(SampleCodec.Sample sample, String name) throws IOException {
        SampleCodec.Field field = sample.fields().get(name);
        if (field == null || field.status() != SampleStatus.OK || field.value() == null
                || !field.value().matches("[0-9]{1,19}"))
            throw new IOException("MISSING_OR_INVALID_" + name);
        try {
            return Long.parseLong(field.value());
        } catch (NumberFormatException e) {
            throw new IOException("INVALID_" + name, e);
        }
    }
}
