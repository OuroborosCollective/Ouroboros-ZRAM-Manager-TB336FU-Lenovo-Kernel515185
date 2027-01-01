package org.ouroboroscollective.ozm;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

/** Explicit, atomic, bounded storage for user-marked baseline sessions. */
public final class SessionStore implements AutoCloseable {
    public static final int MAX_SESSIONS = 10;
    public static final int MAX_SAMPLES = 120;
    public static final int MAX_STORED_BYTES = 256 * 1024;
    private static final Pattern ID = Pattern.compile("session-[A-Za-z0-9-]{1,80}");
    private static final Pattern BUILD = Pattern.compile("[A-Za-z0-9_.:+ -]{1,200}");
    private static final Set<String> ROOT_KEYS = Set.of(
            "schema", "id", "createdUtc", "build", "bootHash", "status",
            "baseline", "samples");
    private static final Set<SampleStatus> STORED_STATUSES = Set.of(
            SampleStatus.OK, SampleStatus.INCOMPLETE, SampleStatus.INVALID);

    /** A stored snapshot is historical; OK describes storage integrity, not a live measurement. */
    public record StoredSession(String id, String createdUtc, String build, String bootHash,
                                SampleCodec.Sample baseline, List<SampleCodec.Sample> samples,
                                SampleStatus status) {
        public StoredSession {
            if (id == null || !ID.matcher(id).matches() || status == null
                    || !STORED_STATUSES.contains(status) || build == null
                    || !BUILD.matcher(build).matches() || build.contains("..")
                    || samples == null || samples.size() > MAX_SAMPLES)
                throw new IllegalArgumentException("Invalid stored session");
            if (bootHash != null && !bootHash.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid boot hash");
            samples = List.copyOf(samples);
            if (status == SampleStatus.OK && baseline == null)
                throw new IllegalArgumentException("Complete session needs a baseline");
            if (status == SampleStatus.INVALID && (baseline != null || !samples.isEmpty()))
                throw new IllegalArgumentException("Invalid session carries data");
            if (status == SampleStatus.INCOMPLETE && baseline == null && !samples.isEmpty())
                throw new IllegalArgumentException("Series needs a baseline");
            BootBinding binding = bootHash == null ? null : BootBinding.fromStorageHash(bootHash);
            if ((baseline != null || !samples.isEmpty())
                    && (binding == null || binding.storageHash() == null))
                throw new IllegalArgumentException("Stored series needs a boot binding");
            validateSeries(baseline, samples, binding);
        }

        public static StoredSession unavailable(String id, SampleStatus status) {
            if (status != SampleStatus.INCOMPLETE && status != SampleStatus.INVALID)
                throw new IllegalArgumentException("Unavailable status required");
            return new StoredSession(id, null, "UNKNOWN", null, null, List.of(), status);
        }
    }

    private static final Object WRITE_LOCK = new Object();

    private final File directory;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private boolean closed;

    public SessionStore(Context context) {
        if (context == null) throw new IllegalArgumentException("CONTEXT");
        File base = context.getNoBackupFilesDir();
        if (base == null) throw new IllegalStateException("NO_BACKUP_DIR");
        directory = new File(base, "ozm");
    }

    /** The only operation that creates a stored session. Existing files are never overwritten. */
    public Future<StoredSession> save(SampleCodec.Sample baseline,
                                      List<SampleCodec.Sample> recent, BootBinding boot) {
        return submit(() -> saveNow(baseline, recent, boot));
    }

    public Future<List<StoredSession>> list() {
        return submit(this::listNow);
    }

    public Future<Boolean> delete(String id) {
        return submit(() -> deleteNow(id));
    }

    /** Deletes only this app's session files, never an exported copy. */
    public Future<Integer> deleteAll() {
        return submit(this::deleteAllNow);
    }

    private <T> Future<T> submit(Callable<T> task) {
        synchronized (this) {
            if (closed) throw new IllegalStateException("CLOSED");
            return writer.submit(task);
        }
    }

    private StoredSession saveNow(SampleCodec.Sample baseline,
                                  List<SampleCodec.Sample> recent, BootBinding boot)
            throws IOException {
        if (baseline == null || baseline.session() <= 0 || baseline.seq() <= 0)
            throw new IOException("NO_BASELINE");
        if (boot == null || boot.storageHash() == null
                || !SampleCodec.hasLiveIdentity(baseline, boot))
            throw new IOException("NO_IDENTITY_BINDING");
        if (recent != null)
            for (SampleCodec.Sample sample : recent)
                if (sample == null) throw new IOException("NULL_SAMPLE");
        List<SampleCodec.Sample> copy = recent == null ? List.of() : List.copyOf(recent);
        if (copy.size() > MAX_SAMPLES) throw new IOException("TOO_MANY_SAMPLES");
        try {
            for (SampleCodec.Sample sample : copy)
                if (!SampleCodec.hasLiveIdentity(sample, boot))
                    throw new IOException("NO_IDENTITY_BINDING");
            validateSeries(baseline, copy, boot);
        } catch (IllegalArgumentException e) {
            throw new IOException("INVALID_SERIES", e);
        }
        String id = "session-" + UUID.randomUUID();
        String bootHash = boot == null ? null : boot.storageHash();
        List<SampleCodec.Sample> stored = new ArrayList<>(copy);
        SampleStatus status = SampleStatus.OK;
        byte[] encoded = encode(id, baseline, stored, bootHash, status);
        // Keep the baseline and the newest possible prefix, but label every omission.
        while (encoded.length > MAX_STORED_BYTES && !stored.isEmpty()) {
            stored.remove(stored.size() - 1);
            status = SampleStatus.INCOMPLETE;
            encoded = encode(id, baseline, stored, bootHash, status);
        }
        if (encoded.length > MAX_STORED_BYTES) throw new IOException("OVERSIZE");
        synchronized (WRITE_LOCK) {
            // Capacity check and create-only commit are one cross-instance transaction.
            if (listNow().size() >= MAX_SESSIONS) throw new IOException("STORAGE_FULL");
            File target = new File(directory, id + ".json");
            writeAtomic(target, encoded);
        }
        return decode(id, encoded);
    }

    private List<StoredSession> listNow() throws IOException {
        synchronized (WRITE_LOCK) {
            File[] files = directory.listFiles((dir, name) ->
                    name.startsWith("session-") && (name.endsWith(".json")
                            || name.endsWith(".json.new") || name.endsWith(".json.bak")));
            if (files == null) return List.of();
            Set<String> ids = new TreeSet<>();
            for (File file : files) {
                int marker = file.getName().indexOf(".json");
                if (marker < 0) continue;
                String id = file.getName().substring(0, marker);
                if (ID.matcher(id).matches()) ids.add(id);
            }
            List<StoredSession> result = new ArrayList<>();
            for (String id : ids) {
                File base = new File(directory, id + ".json");
                File backup = new File(directory, id + ".json.bak");
                File pending = new File(directory, id + ".json.new");
                StoredSession recovered = null;
                // A committed base file wins. If a crash left only an older backup, or the
                // base is corrupt, recover that previous valid session instead of hiding it
                // behind an uncommitted .new file.
                if (base.isFile()) {
                    try {
                        recovered = readFile(base, id);
                    } catch (IOException | RuntimeException ignored) {
                        // Try the backup below; corruption remains visible if no backup works.
                    }
                }
                if (recovered == null && backup.isFile()) {
                    try {
                        recovered = readFile(backup, id);
                    } catch (IOException | RuntimeException ignored) {
                        // Report INVALID below rather than promoting an uncommitted .new file.
                    }
                }
                if (recovered != null) {
                    result.add(recovered);
                } else if (base.exists() || backup.exists()) {
                    result.add(StoredSession.unavailable(id, SampleStatus.INVALID));
                } else if (pending.isFile()) {
                    result.add(StoredSession.unavailable(id, SampleStatus.INCOMPLETE));
                }
            }
            return List.copyOf(result);
        }
    }

    private StoredSession readFile(File file, String id) throws IOException {
        byte[] raw;
        try (InputStream input = Files.newInputStream(file.toPath())) {
            raw = input.readNBytes(MAX_STORED_BYTES + 1);
        }
        if (raw.length > MAX_STORED_BYTES) throw new IOException("OVERSIZE");
        return decode(id, raw);
    }

    private static byte[] encode(String id, SampleCodec.Sample baseline,
                                 List<SampleCodec.Sample> samples, String bootHash,
                                 SampleStatus status) throws IOException {
        try {
            JSONObject root = new JSONObject();
            root.put("schema", SampleCodec.SCHEMA);
            root.put("id", id);
            root.put("createdUtc", Instant.now().toString());
            root.put("build", baseline.build());
            root.put("bootHash", bootHash == null ? JSONObject.NULL : bootHash);
            root.put("status", status.name());
            root.put("baseline", new JSONObject(baseline.toJson(false)));
            JSONArray array = new JSONArray();
            for (SampleCodec.Sample sample : samples)
                array.put(new JSONObject(sample.toJson(false)));
            root.put("samples", array);
            return root.toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            throw new IOException("ENCODE_FAILED", e);
        } catch (RuntimeException e) {
            throw new IOException("ENCODE_FAILED", e);
        }
    }

    private static StoredSession decode(String id, byte[] raw) throws IOException {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw)).toString();
            JSONObject root = new JSONObject(text);
            if (!JsonKeys.of(root).equals(ROOT_KEYS) || root.getInt("schema") != SampleCodec.SCHEMA
                    || !id.equals(root.getString("id")))
                throw new IOException("SCHEMA");
            String created = root.getString("createdUtc");
            Instant.parse(created);
            String build = root.getString("build");
            if (!BUILD.matcher(build).matches() || build.contains(".."))
                throw new IOException("BUILD");
            Object boot = root.get("bootHash");
            String bootHash = boot == JSONObject.NULL ? null : root.getString("bootHash");
            if (bootHash != null && !bootHash.matches("[0-9a-f]{64}"))
                throw new IOException("BOOT_HASH");
            SampleStatus status = SampleStatus.valueOf(root.getString("status"));
            if (!STORED_STATUSES.contains(status)) throw new IOException("STATUS");
            Object baselineObject = root.get("baseline");
            SampleCodec.Sample baseline;
            if (baselineObject == JSONObject.NULL) baseline = null;
            else if (baselineObject instanceof JSONObject)
                baseline = SampleCodec.Sample.fromJson(((JSONObject) baselineObject).toString());
            else throw new IOException("BASELINE_TYPE");
            JSONArray array = root.getJSONArray("samples");
            if (array.length() > MAX_SAMPLES) throw new IOException("TOO_MANY_SAMPLES");
            List<SampleCodec.Sample> samples = new ArrayList<>();
            for (int i = 0; i < array.length(); i++)
                samples.add(SampleCodec.Sample.fromJson(array.getJSONObject(i).toString()));
            BootBinding binding = bootHash == null ? null : BootBinding.fromStorageHash(bootHash);
            if ((baseline != null || !samples.isEmpty())
                    && (binding == null || binding.storageHash() == null))
                throw new IOException("BOOT_BINDING");
            validateSeries(baseline, samples, binding);
            if (baseline != null && !build.equals(baseline.build()))
                throw new IOException("INCOMPLETE_BASELINE");
            if (status == SampleStatus.OK && baseline == null)
                throw new IOException("INCOMPLETE_BASELINE");
            if (status == SampleStatus.INVALID && (baseline != null || !samples.isEmpty()))
                throw new IOException("INVALID_INCOMPLETE");
            if (status == SampleStatus.INCOMPLETE && baseline == null && !samples.isEmpty())
                throw new IOException("INVALID_INCOMPLETE");
            return new StoredSession(id, created, build, bootHash, baseline,
                    List.copyOf(samples), status);
        } catch (CharacterCodingException e) {
            throw new IOException("INVALID_STORED_SESSION", e);
        } catch (JSONException e) {
            throw new IOException("INVALID_STORED_SESSION", e);
        } catch (RuntimeException e) {
            throw new IOException("INVALID_STORED_SESSION", e);
        }
    }

    private static void validateSeries(SampleCodec.Sample baseline,
                                       List<SampleCodec.Sample> samples, BootBinding binding) {
        SampleCodec.validateSeries(baseline, samples, binding);
    }

    private void writeAtomic(File target, byte[] expected) throws IOException {
        synchronized (WRITE_LOCK) {
            if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
                throw new IOException("NO_DIRECTORY");
            File pending = new File(target.getPath() + ".new");
            File backup = new File(target.getPath() + ".bak");
            // A stored session is create-only. Never let AtomicFile move or replace an
            // existing valid session, including a stale recovery artifact.
            if (target.exists() || pending.exists() || backup.exists())
                throw new IOException("TARGET_EXISTS");
            AtomicFile file = new AtomicFile(target);
            FileOutputStream output = null;
            try {
                output = file.startWrite();
                output.write(expected);
                output.getFD().sync();
                // Verify the uncommitted bytes before AtomicFile can remove the old backup.
                byte[] pendingActual;
                try (InputStream input = Files.newInputStream(pending.toPath())) {
                    pendingActual = input.readNBytes(expected.length + 1);
                }
                if (!Arrays.equals(expected, pendingActual))
                    throw new IOException("READBACK_MISMATCH");
                file.finishWrite(output);
                output = null;
                byte[] actual;
                try (InputStream input = Files.newInputStream(target.toPath())) {
                    actual = input.readNBytes(expected.length + 1);
                }
                if (!Arrays.equals(expected, actual)) throw new IOException("READBACK_MISMATCH");
            } catch (IOException | RuntimeException e) {
                if (output != null) {
                    try {
                        file.failWrite(output);
                    } catch (RuntimeException cleanupFailure) {
                        e.addSuppressed(cleanupFailure);
                    }
                }
                // A post-commit target is deliberately left in place. listNow reports
                // it as INVALID, so failed readback evidence remains visible and bounded.
                throw e;
            }
        }
    }

    private boolean deleteNow(String id) throws IOException {
        if (id == null || !ID.matcher(id).matches()) throw new IOException("INVALID_ID");
        synchronized (WRITE_LOCK) {
            boolean deleted = false;
            for (String suffix : List.of(".json", ".json.new", ".json.bak"))
                deleted |= Files.deleteIfExists(new File(directory, id + suffix).toPath());
            return deleted;
        }
    }

    private int deleteAllNow() throws IOException {
        synchronized (WRITE_LOCK) {
            File[] files = directory.listFiles((dir, name) ->
                    name.startsWith("session-") && (name.endsWith(".json")
                            || name.endsWith(".json.new") || name.endsWith(".json.bak")));
            if (files == null) return 0;
            int count = 0;
            for (File file : files) if (Files.deleteIfExists(file.toPath())) count++;
            return count;
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        writer.shutdownNow();
    }
}
