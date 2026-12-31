package org.ouroboroscollective.ozm;

import org.junit.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ExportWriterTest {
    private static final String BUILD_HASH = "1".repeat(64);
    private static final String BOOT_HASH = "2".repeat(64);

    private static SampleCodec.Sample sample(long session, long seq,
                                              SampleCodec.Source source) {
        Map<String, SampleCodec.Field> fields = new HashMap<>();
        fields.put("ram_total", SampleCodec.Field.ok("1", "BYTES", "TOTAL"));
        fields.put("build_hash", SampleCodec.Field.ok(BUILD_HASH, "RAW", "IDENTITY"));
        fields.put("boot_hash", SampleCodec.Field.ok(BOOT_HASH, "RAW", "IDENTITY"));
        return new SampleCodec.Sample(session, seq, source, "KNOWN_BUILD", 10 * seq, fields);
    }

    private static SampleCodec.Sample withBoot(SampleCodec.Sample sample, String hash) {
        Map<String, SampleCodec.Field> fields = new HashMap<>(sample.fields());
        fields.put("boot_hash", SampleCodec.Field.ok(hash, "RAW", "IDENTITY"));
        return new SampleCodec.Sample(sample.session(), sample.seq(), sample.source(),
                sample.build(), sample.timeNanos(), fields);
    }

    @Test public void exportAcceptsOneBoundSeries() throws IOException {
        SampleCodec.Sample baseline = sample(1, 1, SampleCodec.Source.APP);
        SampleCodec.Sample current = sample(1, 2, SampleCodec.Source.APP);
        String json = new String(ExportWriter.encode("0.1.0", baseline, List.of(current)),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(json.contains("ozm-evidence-export"));
        assertFalse(json.contains("bootHash"));
        assertFalse(json.contains("boot_hash"));
    }

    @Test public void exportRejectsBaselineDuplication() {
        SampleCodec.Sample baseline = sample(1, 1, SampleCodec.Source.APP);
        assertThrows(IOException.class,
                () -> ExportWriter.encode("0.1.0", baseline, List.of(baseline)));
    }

    @Test public void exportRejectsMixedSessions() {
        SampleCodec.Sample baseline = sample(1, 1, SampleCodec.Source.APP);
        SampleCodec.Sample current = sample(2, 2, SampleCodec.Source.APP);
        assertThrows(IOException.class,
                () -> ExportWriter.encode("0.1.0", baseline, List.of(current)));
    }

    @Test public void exportRejectsUnboundShellPayload() {
        SampleCodec.Sample raw = sample(0, 0, SampleCodec.Source.SHIZUKU_SHELL);
        assertThrows(IOException.class,
                () -> ExportWriter.encode("0.1.0", raw, List.of()));
    }

    @Test public void storedBaselineCanBeExportedWithLaterLiveSample() throws IOException {
        SampleCodec.Sample liveBaseline = sample(1, 1, SampleCodec.Source.APP);
        SampleCodec.Sample storedBaseline = SampleCodec.Sample.fromJson(liveBaseline.toJson(false));
        SampleCodec.Sample current = sample(1, 2, SampleCodec.Source.APP);
        BootBinding boot = BootBinding.fromStorageHash(BOOT_HASH);
        String json = new String(ExportWriter.encode("0.1.0", storedBaseline,
                List.of(current), boot), java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(json.contains("boot_hash"));
    }

    @Test public void mixedLiveBootHashesAreRejectedBeforeRedaction() {
        SampleCodec.Sample baseline = sample(1, 1, SampleCodec.Source.APP);
        SampleCodec.Sample otherBoot = withBoot(sample(1, 2, SampleCodec.Source.APP),
                "3".repeat(64));
        assertThrows(IOException.class,
                () -> ExportWriter.encode("0.1.0", baseline, List.of(otherBoot)));
    }

    @Test public void redactedBaselineWithoutExplicitBindingIsRejected() {
        SampleCodec.Sample liveBaseline = sample(1, 1, SampleCodec.Source.APP);
        SampleCodec.Sample storedBaseline = SampleCodec.Sample.fromJson(liveBaseline.toJson(false));
        SampleCodec.Sample current = sample(1, 2, SampleCodec.Source.APP);
        assertThrows(IOException.class,
                () -> ExportWriter.encode("0.1.0", storedBaseline, List.of(current)));
    }
}
