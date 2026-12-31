package org.ouroboroscollective.ozm;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;

/** Boot binding kept out of samples and exports; only a one-way hash is persisted. */
public final class BootBinding {
    private static final Path BOOT_ID = Path.of("/proc/sys/kernel/random/boot_id");
    private static final int MAX_BOOT_ID_BYTES = 128;
    private static final Pattern UUID = Pattern.compile(
            "[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-"
            + "[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}");

    private final String hash;

    private BootBinding(String hash) { this.hash = hash; }

    public static BootBinding current() {
        try (InputStream input = Files.newInputStream(BOOT_ID)) {
            byte[] raw = input.readNBytes(MAX_BOOT_ID_BYTES + 1);
            if (raw.length > MAX_BOOT_ID_BYTES) return new BootBinding(null);
            final String value;
            try {
                value = StandardCharsets.US_ASCII.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(raw)).toString().trim();
            } catch (CharacterCodingException e) {
                return new BootBinding(null);
            }
            if (!UUID.matcher(value).matches()) return new BootBinding(null);
            return new BootBinding(sha256(value));
        } catch (IOException | SecurityException e) {
            return new BootBinding(null);
        }
    }

    public static BootBinding fromStorageHash(String hash) {
        if (hash == null) return new BootBinding(null);
        if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("boot hash");
        return new BootBinding(hash);
    }

    public boolean same(BootBinding other) {
        return other != null && hash != null && hash.equals(other.hash);
    }

    public boolean sameHash(String otherHash) {
        return hash != null && hash.equals(otherHash);
    }

    /** Null means unknown; this value is for private storage, never for export. */
    public String storageHash() { return hash; }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(64);
            for (byte b : digest) out.append(String.format("%02x", b & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
