package org.ouroboroscollective.ozm;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** User-selected SAF export of redacted samples with explicit readback status. */
public final class ExportWriter {
    public static final int REQUEST_CREATE_DOCUMENT = 4101;
    public static final int MAX_EXPORT_BYTES = 256 * 1024;
    private static final String REDACTION =
            "paths-serial-mac-ip-logcat-app-list-removed";

    public record Result(boolean written, boolean readback, long bytes, String sha256,
                         String status) {
        public Result {
            if (!written || sha256 == null || status == null)
                throw new IllegalArgumentException("Invalid export result");
        }
    }

    private ExportWriter() {}

    public static Intent createDocumentIntent() {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("application/json")
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_TITLE, "ozm-diagnose.json");
    }

    /** Encodes only SampleCodec's redacted representation; no path or device identifier is added. */
    public static byte[] encode(String appVersion, SampleCodec.Sample baseline,
                                List<SampleCodec.Sample> samples) throws IOException {
        return encode(appVersion, baseline, samples, null);
    }

    /**
     * Validates the original samples before boot hashes are removed. The optional binding
     * permits a stored sample without boot_hash only when the caller supplies the same
     * explicit BootBinding for the complete series.
     */
    public static byte[] encode(String appVersion, SampleCodec.Sample baseline,
                                List<SampleCodec.Sample> samples, BootBinding seriesBoot)
            throws IOException {
        if (appVersion == null || !appVersion.matches("[A-Za-z0-9_.:-]{1,100}")
                || samples == null || samples.size() > SamplingSession.MAX_SAMPLES
                || (baseline == null && samples.isEmpty()))
            throw new IOException("INVALID_EXPORT_INPUT");
        final List<SampleCodec.Sample> originalSamples = new ArrayList<>(samples);
        try {
            // This gate must happen before redaction: otherwise two different live boot
            // hashes would become indistinguishable and could be exported as one series.
            SampleCodec.validateSeries(baseline, originalSamples, seriesBoot);
        } catch (IllegalArgumentException e) {
            throw new IOException("MIXED_EXPORT_SERIES", e);
        }
        final SampleCodec.Sample exportBaseline;
        final List<SampleCodec.Sample> exportSamples = new ArrayList<>();
        try {
            exportBaseline = redact(baseline);
            for (SampleCodec.Sample sample : originalSamples) exportSamples.add(redact(sample));
            // Recheck the exact redacted representation that will cross the SAF boundary.
            // The original hashes were already validated above; a derived private binding
            // lets the redacted representation retain the same series semantics.
            BootBinding redactionBinding = seriesBoot;
            if (redactionBinding == null) {
                SampleCodec.Sample reference = baseline != null ? baseline : originalSamples.get(0);
                SampleCodec.Field boot = reference.fields().get("boot_hash");
                if (boot != null && boot.status() == SampleStatus.OK
                        && boot.value() != null)
                    redactionBinding = BootBinding.fromStorageHash(boot.value());
            }
            SampleCodec.validateSeries(exportBaseline, exportSamples, redactionBinding);
        } catch (RuntimeException e) {
            throw new IOException("MIXED_EXPORT_SERIES", e);
        }
        try {
            JSONObject root = new JSONObject();
            root.put("schema", SampleCodec.SCHEMA);
            root.put("format", "ozm-evidence-export");
            root.put("appVersion", appVersion);
            root.put("createdUtc", Instant.now().toString());
            root.put("redaction", REDACTION);
            root.put("baseline", exportBaseline == null ? JSONObject.NULL
                    : new JSONObject(exportBaseline.toJson(false)));
            JSONArray array = new JSONArray();
            for (SampleCodec.Sample sample : exportSamples)
                array.put(new JSONObject(sample.toJson(false)));
            root.put("samples", array);
            byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_EXPORT_BYTES) throw new IOException("OVERSIZE");
            return bytes;
        } catch (JSONException e) {
            throw new IOException("ENCODE_FAILED", e);
        } catch (RuntimeException e) {
            throw new IOException("ENCODE_FAILED", e);
        }
    }

    private static SampleCodec.Sample redact(SampleCodec.Sample sample) {
        return sample == null ? null : SampleCodec.Sample.fromJson(sample.toJson(false));
    }

    /**
     * Writes and closes the provider stream first. A returned result always means the write
     * completed; readback=false explicitly means that verification was not possible or failed.
     */
    public static Result write(Context context, Uri uri, byte[] payload) throws IOException {
        if (context == null || uri == null || payload == null || payload.length == 0
                || payload.length > MAX_EXPORT_BYTES)
            throw new IOException("INVALID_EXPORT");
        final byte[] expected = payload.clone();
        final String expectedHash = sha256(expected);
        try {
            OutputStream output = context.getContentResolver().openOutputStream(uri, "w");
            if (output == null) throw new IOException("NO_OUTPUT_STREAM");
            try (OutputStream closeable = output) {
                closeable.write(expected);
                closeable.flush();
            }
        } catch (IOException | RuntimeException e) {
            throw new IOException("WRITE_FAILED", e);
        }

        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null)
                return new Result(true, false, expected.length, expectedHash,
                        "WRITTEN_NOT_READBACK");
            MessageDigest digest = newDigest();
            long count = 0;
            byte[] buffer = new byte[8192];
            while (true) {
                int read = input.read(buffer);
                if (read < 0) break;
                if (read == 0) continue;
                count += read;
                if (count > MAX_EXPORT_BYTES)
                    return new Result(true, false, count, expectedHash, "READBACK_OVERSIZE");
                digest.update(buffer, 0, read);
            }
            String actualHash = hex(digest.digest());
            if (count != expected.length || !expectedHash.equals(actualHash))
                return new Result(true, false, count, actualHash, "READBACK_MISMATCH");
            return new Result(true, true, count, actualHash, "VERIFIED");
        } catch (IOException | RuntimeException e) {
            return new Result(true, false, expected.length, expectedHash,
                    "WRITTEN_NOT_READBACK");
        }
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String sha256(byte[] value) {
        return hex(newDigest().digest(value));
    }

    private static String hex(byte[] value) {
        StringBuilder out = new StringBuilder(value.length * 2);
        for (byte b : value) out.append(String.format("%02x", b & 0xff));
        return out.toString();
    }
}
