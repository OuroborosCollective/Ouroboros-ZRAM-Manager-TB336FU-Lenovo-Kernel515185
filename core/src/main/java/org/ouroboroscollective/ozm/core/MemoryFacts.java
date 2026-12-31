package org.ouroboroscollective.ozm.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class MemoryFacts {
    public static final long GIB = 1L << 30;
    private static final Set<String> FIELDS = Set.of(
            "MemTotal", "MemAvailable", "SwapTotal", "SwapFree");

    private MemoryFacts() {}

    public record Snapshot(long ramBytes, long availableBytes,
                           long swapBytes, long freeSwapBytes) {
        public Snapshot {
            if (ramBytes <= 0 || availableBytes < 0 || availableBytes > ramBytes
                    || swapBytes < 0 || freeSwapBytes < 0 || freeSwapBytes > swapBytes)
                throw new IllegalArgumentException("Invalid snapshot");
        }
        public long usedSwapBytes() { return swapBytes - freeSwapBytes; }
        public boolean aboveFourGiB() { return swapBytes > 4L * GIB; }
    }

    public static Snapshot parseMeminfo(String raw) {
        if (raw == null || raw.length() > 65536)
            throw new IllegalArgumentException("No bounded sample");
        Map<String, Long> data = new HashMap<>();
        for (String line : raw.split("\n")) {
            int p = line.indexOf(':');
            if (p <= 0) continue;
            String name = line.substring(0, p);
            if (!FIELDS.contains(name)) continue;
            String[] v = line.substring(p + 1).trim().split("\\s+");
            if (data.containsKey(name) || v.length != 2 || !"kB".equals(v[1])
                    || !v[0].matches("[0-9]{1,19}"))
                throw new IllegalArgumentException("Bad key " + name);
            data.put(name, Math.multiplyExact(Long.parseLong(v[0]), 1024L));
        }
        if (!data.keySet().equals(FIELDS))
            throw new IllegalArgumentException("Incomplete");
        return new Snapshot(data.get("MemTotal"), data.get("MemAvailable"),
                data.get("SwapTotal"), data.get("SwapFree"));
    }

    public enum Capability { UNKNOWN, ABSENT, BIT_PRESENT_ONLY }

    public static Capability inspect(String capEffHex) {
        if (capEffHex == null || !capEffHex.matches("[A-Fa-f0-9]{1,16}"))
            return Capability.UNKNOWN;
        long caps = Long.parseUnsignedLong(capEffHex, 16);
        return (caps & (1L << 21)) == 0 ? Capability.ABSENT
                                      : Capability.BIT_PRESENT_ONLY;
    }

    public enum Readback { UNKNOWN, UNCHANGED, REDUCED, INCREASED }

    public static Readback compare(Snapshot a, Snapshot b,
                                   boolean sameBuildBootAndSource) {
        if (!sameBuildBootAndSource || a == null || b == null
                || a.ramBytes() != b.ramBytes()) return Readback.UNKNOWN;
        if (a.swapBytes() == b.swapBytes()) return Readback.UNCHANGED;
        return b.swapBytes() > a.swapBytes() ? Readback.INCREASED
                                            : Readback.REDUCED;
    }
}
