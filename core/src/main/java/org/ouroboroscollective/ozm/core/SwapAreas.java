package org.ouroboroscollective.ozm.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Strict parser for /proc/swaps. Source paths are deliberately not retained. */
public final class SwapAreas {
    private static final Pattern ZRAM = Pattern.compile("/dev/(block/)?zram[0-9]+");
    private static final Pattern UNSIGNED = Pattern.compile("[0-9]{1,19}");
    private static final Pattern PRIORITY = Pattern.compile("-?[0-9]{1,6}");

    private SwapAreas() {}

    public enum Kind { FILE, PARTITION }

    public record Area(int index, boolean zram, Kind kind,
                       long sizeKiB, long usedKiB, int priority) {
        public Area {
            if (index < 0 || sizeKiB <= 0 || usedKiB < 0 || usedKiB > sizeKiB)
                throw new IllegalArgumentException("Invalid swap area");
        }
    }

    public static List<Area> parse(String raw) {
        if (raw == null || raw.length() > 65536)
            throw new IllegalArgumentException("No bounded swap sample");
        String[] lines = raw.split("\\n", -1);
        if (lines.length == 0 || !java.util.Arrays.equals(
                lines[0].trim().split("\\s+"),
                new String[]{"Filename", "Type", "Size", "Used", "Priority"}))
            throw new IllegalArgumentException("Bad swap header");
        List<Area> result = new ArrayList<>();
        Set<String> paths = new HashSet<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] fields = line.split("\\s+");
            if (fields.length != 5) throw new IllegalArgumentException("Bad swap row");
            String path = fields[0];
            if (!paths.add(path)) throw new IllegalArgumentException("Duplicate swap path");
            Kind kind;
            if (fields[1].equals("file")) kind = Kind.FILE;
            else if (fields[1].equals("partition")) kind = Kind.PARTITION;
            else throw new IllegalArgumentException("Bad swap type");
            if (!UNSIGNED.matcher(fields[2]).matches()
                    || !UNSIGNED.matcher(fields[3]).matches()
                    || !PRIORITY.matcher(fields[4]).matches())
                throw new IllegalArgumentException("Bad swap number");
            final long size;
            final long used;
            try {
                size = Long.parseLong(fields[2]);
                used = Long.parseLong(fields[3]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Bad swap number", e);
            }
            int priority;
            try {
                priority = Integer.parseInt(fields[4]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Bad swap priority", e);
            }
            result.add(new Area(result.size(), ZRAM.matcher(path).matches(), kind,
                    size, used, priority));
        }
        return List.copyOf(result);
    }
}
