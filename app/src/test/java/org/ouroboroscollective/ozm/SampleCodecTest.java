package org.ouroboroscollective.ozm;

import org.junit.Test;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class SampleCodecTest {
    private static SampleCodec.Sample sample(long session, long seq,
                                              SampleCodec.Source source, long time,
                                              Map<String, SampleCodec.Field> fields) {
        Map<String, SampleCodec.Field> bound = new HashMap<>(fields);
        bound.putIfAbsent("build_hash", SampleCodec.Field.ok("1".repeat(64),
                "RAW", "IDENTITY"));
        bound.putIfAbsent("boot_hash", SampleCodec.Field.ok("2".repeat(64),
                "RAW", "IDENTITY"));
        return new SampleCodec.Sample(session, seq, source, "KNOWN_BUILD", time, bound);
    }

    @Test public void jsonRoundTripKeepsErrorWithoutValue() {
        SampleCodec.Sample original = sample(1, 1, SampleCodec.Source.APP, 10,
                Map.of("property_ro_debuggable", SampleCodec.Field.error(SampleStatus.DENIED,
                        "RAW", "FACTORY")));
        SampleCodec.Sample decoded = SampleCodec.Sample.fromJson(original.toJson());
        assertEquals(SampleStatus.DENIED,
                decoded.fields().get("property_ro_debuggable").status());
        assertNull(decoded.fields().get("property_ro_debuggable").value());
        assertFalse(original.toJson().contains("\"value\":null"));
    }

    @Test public void shellPayloadIsBoundOnlyByHost() {
        SampleCodec.Sample raw = sample(0, 0, SampleCodec.Source.SHIZUKU_SHELL, 10,
                Map.of("ram_total", SampleCodec.Field.ok("1000", "BYTES", "TOTAL")));
        SampleCodec.Sample bound = SampleCodec.rebindShell(raw, 7, 9);
        assertEquals(7, bound.session());
        assertEquals(9, bound.seq());
        assertEquals(SampleCodec.Source.SHIZUKU_SHELL, bound.source());
    }

    @Test public void shellViewsRejectDuplicatesAndMixedBuilds() {
        SampleCodec.Sample a = sample(0, 0, SampleCodec.Source.SHIZUKU_SHELL, 10,
                Map.of("ram_total", SampleCodec.Field.ok("1", "BYTES", "TOTAL")));
        SampleCodec.Sample duplicate = sample(0, 0, SampleCodec.Source.SHIZUKU_SHELL, 11,
                Map.of("ram_total", SampleCodec.Field.ok("2", "BYTES", "TOTAL")));
        SampleCodec.Sample third = sample(0, 0, SampleCodec.Source.SHIZUKU_SHELL, 12,
                Map.of("swap_total", SampleCodec.Field.ok("3", "BYTES", "TOTAL")));
        assertThrows(IllegalArgumentException.class,
                () -> SampleCodec.mergeShell(List.of(a, duplicate, third), 1, 1));
        SampleCodec.Sample other = new SampleCodec.Sample(0, 0,
                SampleCodec.Source.SHIZUKU_SHELL, "UNVERIFIED_BUILD", 11,
                Map.of("available_mem", SampleCodec.Field.ok("2", "BYTES", "TOTAL")));
        assertThrows(IllegalArgumentException.class,
                () -> SampleCodec.mergeShell(List.of(a, other, third), 1, 1));
    }

    @Test public void bootHashIsInternalOnly() {
        SampleCodec.Sample original = sample(1, 1, SampleCodec.Source.APP, 10,
                Map.of("boot_hash", SampleCodec.Field.ok("a".repeat(64), "RAW", "IDENTITY")));
        assertTrue(original.toJson().contains("boot_hash"));
        String exported = original.toJson(false);
        assertFalse(exported.contains("boot_hash"));
        assertFalse(SampleCodec.Sample.fromJson(exported).fields().containsKey("boot_hash"));
    }

    @Test public void baselineIsNotDuplicatedInSeries() {
        SampleCodec.Sample baseline = sample(1, 1, SampleCodec.Source.APP, 10,
                Map.of("ram_total", SampleCodec.Field.ok("1000", "BYTES", "TOTAL")));
        assertThrows(IllegalArgumentException.class,
                () -> SampleCodec.validateSeries(baseline, List.of(baseline)));
        SampleCodec.Sample later = sample(1, 2, SampleCodec.Source.APP, 20,
                Map.of("ram_total", SampleCodec.Field.ok("1000", "BYTES", "TOTAL")));
        SampleCodec.validateSeries(baseline, List.of(later));
    }

    @Test public void differentBootHashesAreNotASeries() {
        SampleCodec.Sample first = sample(1, 1, SampleCodec.Source.APP, 10,
                Map.of("boot_hash", SampleCodec.Field.ok("a".repeat(64), "RAW", "IDENTITY")));
        SampleCodec.Sample second = sample(1, 2, SampleCodec.Source.APP, 20,
                Map.of("boot_hash", SampleCodec.Field.ok("b".repeat(64), "RAW", "IDENTITY")));
        assertFalse(SampleCodec.sameSeries(first, second));
    }

    @Test public void equalErrorBootStatesAreNotComparable() {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        fields.put("build_hash", SampleCodec.Field.ok("1".repeat(64), "RAW", "IDENTITY"));
        fields.put("boot_hash", SampleCodec.Field.error(SampleStatus.NOT_FOUND,
                "RAW", "IDENTITY"));
        SampleCodec.Sample first = new SampleCodec.Sample(1, 1, SampleCodec.Source.APP,
                "KNOWN_BUILD", 10, fields);
        SampleCodec.Sample second = new SampleCodec.Sample(1, 2, SampleCodec.Source.APP,
                "KNOWN_BUILD", 20, fields);
        assertFalse(SampleCodec.sameSeries(first, second));
        assertThrows(IllegalArgumentException.class,
                () -> SampleCodec.validateSeries(first, List.of(second)));
    }

    @Test public void explicitBindingSupportsRedactedStorageWithoutWeakeningLiveHashes() {
        SampleCodec.Sample live = sample(1, 1, SampleCodec.Source.APP, 10, Map.of());
        SampleCodec.Sample stored = SampleCodec.Sample.fromJson(live.toJson(false));
        SampleCodec.Sample later = sample(1, 2, SampleCodec.Source.APP, 20, Map.of());
        BootBinding boot = BootBinding.fromStorageHash("2".repeat(64));
        assertTrue(SampleCodec.sameSeries(stored, later, boot, boot));
        BootBinding other = BootBinding.fromStorageHash("3".repeat(64));
        assertFalse(SampleCodec.sameSeries(stored, later, boot, other));
    }

    @Test public void liveIdentityRequiresHashesEvenWithExplicitBinding() {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        fields.put("build_hash", SampleCodec.Field.ok("1".repeat(64), "RAW", "IDENTITY"));
        SampleCodec.Sample missingBoot = new SampleCodec.Sample(1, 1,
                SampleCodec.Source.APP, "KNOWN_BUILD", 10, fields);
        BootBinding boot = BootBinding.fromStorageHash("2".repeat(64));
        assertFalse(SampleCodec.hasLiveIdentity(missingBoot, boot));
        SampleCodec.Sample valid = sample(1, 1, SampleCodec.Source.APP, 10, Map.of());
        assertTrue(SampleCodec.hasLiveIdentity(valid, boot));
        SampleCodec.Sample wrongBoot = sample(1, 1, SampleCodec.Source.APP, 10,
                Map.of("boot_hash", SampleCodec.Field.ok("3".repeat(64), "RAW", "IDENTITY")));
        assertFalse(SampleCodec.hasLiveIdentity(wrongBoot, boot));
    }

    @Test public void unknownSchemaIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> SampleCodec.Sample.fromJson("{\"schema\":99}"));
    }
}
