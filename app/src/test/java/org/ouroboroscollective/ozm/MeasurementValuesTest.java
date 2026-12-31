package org.ouroboroscollective.ozm;

import org.junit.Test;
import org.ouroboroscollective.ozm.core.MemoryFacts;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class MeasurementValuesTest {
    private static final String BUILD_HASH = "a".repeat(64);
    private static final String BOOT_HASH = "b".repeat(64);

    private static SampleCodec.Sample sample(long session, long seq, long time,
                                              long swap, long free) {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        fields.put("build_hash", SampleCodec.Field.ok(BUILD_HASH, "RAW", "IDENTITY"));
        fields.put("boot_hash", SampleCodec.Field.ok(BOOT_HASH, "RAW", "IDENTITY"));
        fields.put("ram_total", SampleCodec.Field.ok("1000", "BYTES", "TOTAL"));
        fields.put("ram_available", SampleCodec.Field.ok("400", "BYTES", "TOTAL"));
        fields.put("swap_total", SampleCodec.Field.ok(Long.toString(swap), "BYTES", "TOTAL"));
        fields.put("swap_free", SampleCodec.Field.ok(Long.toString(free), "BYTES", "TOTAL"));
        return new SampleCodec.Sample(session, seq, SampleCodec.Source.APP,
                "KNOWN_BUILD", time, fields);
    }

    @Test public void comparisonRequiresSameBootBuildSourceAndSession() {
        SampleCodec.Sample before = sample(1, 1, 10, 500, 100);
        SampleCodec.Sample after = sample(1, 2, 20, 600, 100);
        BootBinding boot = BootBinding.fromStorageHash(BOOT_HASH);
        assertEquals(MemoryFacts.Readback.INCREASED,
                MeasurementValues.compare(before, after, boot, boot));
        BootBinding otherBoot = BootBinding.fromStorageHash("c".repeat(64));
        assertEquals(MemoryFacts.Readback.UNKNOWN,
                MeasurementValues.compare(before, after, boot, otherBoot));
        SampleCodec.Sample otherSession = sample(2, 2, 20, 600, 100);
        assertEquals(MemoryFacts.Readback.UNKNOWN,
                MeasurementValues.compare(before, otherSession, boot, boot));
    }

    @Test public void capacityAndUsageAreReportedSeparately() {
        SampleCodec.Sample before = sample(1, 1, 10, 500, 100);
        SampleCodec.Sample after = sample(1, 2, 20, 600, 100);
        BootBinding boot = BootBinding.fromStorageHash(BOOT_HASH);
        MeasurementValues.Comparison result = MeasurementValues.compareDetailed(
                before, after, boot, boot);
        assertEquals(MemoryFacts.Readback.INCREASED, result.capacity());
        assertEquals(MeasurementValues.UsageReadback.INCREASED, result.usage());
        assertEquals(Long.valueOf(100), result.usageDeltaBytes());

        SampleCodec.Sample sameCapacity = sample(1, 3, 30, 500, 50);
        MeasurementValues.Comparison usageOnly = MeasurementValues.compareDetailed(
                before, sameCapacity, boot, boot);
        assertEquals(MemoryFacts.Readback.UNCHANGED, usageOnly.capacity());
        assertEquals(MeasurementValues.UsageReadback.INCREASED, usageOnly.usage());
        assertEquals(Long.valueOf(50), usageOnly.usageDeltaBytes());
    }

    @Test public void missingCounterDoesNotBecomeZero() {
        SampleCodec.Sample before = sample(1, 1, 10, 500, 100);
        SampleCodec.Sample original = sample(1, 2, 20, 600, 100);
        Map<String, SampleCodec.Field> fields = new HashMap<>(original.fields());
        fields.remove("swap_total");
        SampleCodec.Sample after = new SampleCodec.Sample(1, 2, SampleCodec.Source.APP,
                "KNOWN_BUILD", 20, fields);
        BootBinding boot = BootBinding.fromStorageHash(BOOT_HASH);
        assertEquals(MemoryFacts.Readback.UNKNOWN,
                MeasurementValues.compare(before, after, boot, boot));
    }

    @Test public void storedBaselineUsesSeparateBootBinding() {
        SampleCodec.Sample live = sample(1, 1, 10, 500, 100);
        SampleCodec.Sample stored = SampleCodec.Sample.fromJson(live.toJson(false));
        SampleCodec.Sample after = sample(1, 2, 20, 600, 100);
        BootBinding boot = BootBinding.fromStorageHash(BOOT_HASH);
        assertEquals(MemoryFacts.Readback.INCREASED,
                MeasurementValues.compare(stored, after, boot, boot));
    }
}
