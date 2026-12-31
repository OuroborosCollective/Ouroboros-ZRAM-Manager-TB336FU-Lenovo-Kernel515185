package org.ouroboroscollective.ozm;

import org.ouroboroscollective.ozm.core.SampleStatus;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/** Fixed-path, bounded readers. Callers cannot supply a path or command. */
public final class NodeReader {
    public static final int MAX_SOURCE_BYTES = 65_536;

    public enum Node {
        MEMINFO("/proc/meminfo"),
        SWAPS("/proc/swaps"),
        PSI("/proc/pressure/memory"),
        SELF_STATUS("/proc/self/status"),
        SELINUX("/proc/self/attr/current"),
        ZRAM_DISKSIZE("/sys/block/zram0/disksize"),
        ZRAM_MM_STAT("/sys/block/zram0/mm_stat"),
        ZRAM_BACKING_DEV("/sys/block/zram0/backing_dev"),
        ZRAM_BD_STAT("/sys/block/zram0/bd_stat");

        private final String path;
        Node(String path) { this.path = path; }
    }

    public record Result(SampleStatus status, String value) {
        public Result {
            if (status == null || (status == SampleStatus.OK) != (value != null))
                throw new IllegalArgumentException("Invalid read result");
        }
        public static Result error(SampleStatus status) {
            if (status == null || status == SampleStatus.OK)
                throw new IllegalArgumentException("Error status required");
            return new Result(status, null);
        }
    }

    private NodeReader() {}

    public static Result read(Node node) {
        if (node == null) return Result.error(SampleStatus.INVALID);
        try (InputStream input = Files.newInputStream(Path.of(node.path))) {
            byte[] raw = input.readNBytes(MAX_SOURCE_BYTES + 1);
            if (raw.length > MAX_SOURCE_BYTES) return Result.error(SampleStatus.OVERSIZE);
            try {
                String value = StandardCharsets.US_ASCII.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(raw)).toString();
                return new Result(SampleStatus.OK, value);
            } catch (CharacterCodingException e) {
                return Result.error(SampleStatus.INVALID);
            }
        } catch (NoSuchFileException e) {
            return Result.error(SampleStatus.NOT_FOUND);
        } catch (AccessDeniedException | SecurityException e) {
            return Result.error(SampleStatus.DENIED);
        } catch (IOException e) {
            return Result.error(SampleStatus.IO_ERROR);
        }
    }
}
