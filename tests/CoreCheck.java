import org.ouroboroscollective.ozm.core.MemoryFacts;
import static org.ouroboroscollective.ozm.core.MemoryFacts.*;
import java.nio.file.*;
import java.util.zip.ZipFile;

public final class CoreCheck {
    private static int checked;
    static void require(boolean ok) {
        if (!ok) throw new AssertionError("case " + (checked + 1));
        checked++;
    }
    static void rejects(String s) {
        try {
            parseMeminfo(s);
            throw new AssertionError("invalid input accepted");
        } catch (IllegalArgumentException | ArithmeticException expected) {
            checked++;
        }
    }
    public static void main(String[] args) throws Exception {
        String dec = "MemTotal: 10 kB\nMemAvailable: 4 kB\n"
                   + "SwapTotal: 5 kB\nSwapFree: 1 kB\n";
        Snapshot s = parseMeminfo(dec);
        require(s.usedSwapBytes() == 4096L);
        require(!s.aboveFourGiB());
        require(!new Snapshot(1,0,4*GIB,0).aboveFourGiB());
        require(new Snapshot(1,0,60*GIB,0).aboveFourGiB());
        require(inspect(null) == Capability.UNKNOWN);
        require(inspect("xyz") == Capability.UNKNOWN);
        require(inspect("00000000") == Capability.ABSENT);
        require(inspect("0000000000200000") == Capability.BIT_PRESENT_ONLY);
        require(inspect("8000000000000000") == Capability.ABSENT);
        require(compare(s, s, false) == Readback.UNKNOWN);
        require(compare(null, s, true) == Readback.UNKNOWN);
        require(compare(s, s, true) == Readback.UNCHANGED);
        Snapshot big = new Snapshot(s.ramBytes(), 0, 8*GIB, 0);
        require(compare(s, big, true) == Readback.INCREASED);
        require(compare(big, s, true) == Readback.REDUCED);
        rejects(dec + "SwapFree: 1 kB\n");
        rejects(dec.replace("5 kB", "5 MB"));
        rejects(dec.replace("5 kB", "0 kB"));
        rejects(dec.replace("4 kB", "40 kB"));
        rejects(dec.replace("10 kB", "9999999999999999 kB"));
        rejects(dec.replace("4 kB", "-4 kB"));
        rejects("");
        for (String file : args) {
            try (ZipFile z = new ZipFile(file)) {
                var in = z.getInputStream(z.getEntry("FS/proc/meminfo"));
                try (in) {
                    var r = MemoryFacts.parseMeminfo(
                            new String(in.readNBytes(65537),
                                java.nio.charset.StandardCharsets.US_ASCII));
                    require(r.ramBytes() == 3880664L * 1024);
                    require(r.swapBytes() == 2872992L * 1024);
                    require(!r.aboveFourGiB());
                    System.out.println("report: usedKiB=" + r.usedSwapBytes()/1024);
                }
            }
        }
        System.out.println("PASS: " + checked + " checks, reports=" + args.length);
    }
}
