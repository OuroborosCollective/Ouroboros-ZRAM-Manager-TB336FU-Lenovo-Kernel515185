package org.ouroboroscollective.ozm.core;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Parser and bounded comparison for /proc/pressure/memory. */
public final class Psi {
    private static final Pattern UNSIGNED = Pattern.compile("[0-9]{1,19}");

    private Psi() {}

    public record Snapshot(Long someTotalMicros, Long fullTotalMicros) {}

    public static Snapshot parse(String raw) {
        if (raw == null || raw.length() > 65536)
            throw new IllegalArgumentException("No bounded PSI sample");
        Map<String, Long> values = new HashMap<>();
        for (String line : raw.split("\\n")) {
            if (line.isBlank()) continue;
            String[] fields = line.trim().split("\\s+");
            if (fields.length < 2 || !(fields[0].equals("some") || fields[0].equals("full")))
                throw new IllegalArgumentException("Bad PSI row");
            if (values.containsKey(fields[0]) || !fields[fields.length - 1].startsWith("total="))
                throw new IllegalArgumentException("Bad PSI counter");
            String number = fields[fields.length - 1].substring(6);
            if (!UNSIGNED.matcher(number).matches())
                throw new IllegalArgumentException("Bad PSI number");
            try {
                values.put(fields[0], Long.parseLong(number));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Bad PSI number", e);
            }
        }
        if (values.isEmpty()) throw new IllegalArgumentException("Empty PSI");
        return new Snapshot(values.get("some"), values.get("full"));
    }

    /** Returns NaN when a continuous, non-decreasing window is not available. */
    public static double pressurePercent(Snapshot before, Snapshot after,
                                         long elapsedMicros, boolean sameWindow) {
        if (!sameWindow || before == null || after == null || elapsedMicros <= 0
                || before.fullTotalMicros == null || after.fullTotalMicros == null)
            return Double.NaN;
        long beforeValue = before.fullTotalMicros;
        long afterValue = after.fullTotalMicros;
        if (afterValue < beforeValue) return Double.NaN;
        double delta = (double) afterValue - (double) beforeValue;
        return 100.0 * delta / (double) elapsedMicros;
    }
}
