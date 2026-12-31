package org.ouroboroscollective.ozm;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Real private-storage checks; no Android or device result is inferred from a host fixture. */
@RunWith(AndroidJUnit4.class)
public class SessionStoreInstrumentedTest {
    private static final String BUILD_HASH = "1".repeat(64);
    private static final String BOOT_HASH = "2".repeat(64);

    private static SampleCodec.Sample sample(long seq, String bootHash) {
        return new SampleCodec.Sample(1, seq, SampleCodec.Source.APP, "KNOWN_BUILD", seq * 10,
                Map.of(
                        "build_hash", SampleCodec.Field.ok(BUILD_HASH, "RAW", "IDENTITY"),
                        "boot_hash", SampleCodec.Field.ok(bootHash, "RAW", "IDENTITY"),
                        "ram_total", SampleCodec.Field.ok("1000", "BYTES", "TOTAL")));
    }

    private static <T> T await(Future<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    @Test public void savedSessionAndBackupAreReadBack() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        try (SessionStore store = new SessionStore(context)) {
            await(store.deleteAll());
            BootBinding boot = BootBinding.fromStorageHash(BOOT_HASH);
            SessionStore.StoredSession saved = await(store.save(sample(1, BOOT_HASH),
                    List.of(), boot));
            assertEquals(SampleStatus.OK, saved.status());
            assertEquals(saved.id(), await(store.list()).get(0).id());

            File directory = new File(context.getNoBackupFilesDir(), "ozm");
            File base = new File(directory, saved.id() + ".json");
            File backup = new File(directory, saved.id() + ".json.bak");
            Files.move(base.toPath(), backup.toPath());
            Files.write(new File(directory, saved.id() + ".json.new").toPath(), new byte[]{1});
            List<SessionStore.StoredSession> recovered = await(store.list());
            assertEquals(1, recovered.size());
            assertEquals(saved.id(), recovered.get(0).id());
            assertEquals(SampleStatus.OK, recovered.get(0).status());
            assertTrue(await(store.deleteAll()) >= 2);
        }
    }

    @Test public void mixedBootSeriesCannotBeStored() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        try (SessionStore store = new SessionStore(context)) {
            await(store.deleteAll());
            BootBinding boot = BootBinding.fromStorageHash(BOOT_HASH);
            Future<SessionStore.StoredSession> pending = store.save(sample(1, BOOT_HASH),
                    List.of(sample(2, "3".repeat(64))), boot);
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> pending.get(10, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof IOException);
            assertTrue(await(store.list()).isEmpty());
        }
    }
}
