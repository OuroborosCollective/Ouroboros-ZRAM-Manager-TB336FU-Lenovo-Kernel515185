import org.ouroboroscollective.ozm.core.MemoryFacts;
import org.ouroboroscollective.ozm.core.Psi;
import org.ouroboroscollective.ozm.core.SwapAreas;
import java.util.List;

/** Additional host-side regression checks; no device or production measurement is used. */
public final class CoreExtendedCheck {
    private static int checked;
    static void require(boolean value) {
        if (!value) throw new AssertionError("extended case " + (checked + 1));
        checked++;
    }
    static void rejectsSwap(String value) {
        try {
            SwapAreas.parse(value);
            throw new AssertionError("invalid swap input accepted");
        } catch (IllegalArgumentException expected) {
            checked++;
        }
    }
    public static void main(String[] args) {
        List<SwapAreas.Area> areas = SwapAreas.parse(
                "Filename Type Size Used Priority\n"
                + "/dev/block/zram0 partition 8 6 300\n"
                + "/private/path file 7 3 -2\n");
        require(areas.size() == 2);
        require(areas.get(0).zram());
        require(!areas.get(1).zram());
        require(areas.get(1).priority() == -2);
        require(!areas.toString().contains("private/path"));
        List<SwapAreas.Area> aligned = SwapAreas.parse(
                "Filename   Type       Size   Used   Priority\n"
                + "  /dev/block/zram0   partition   8   6   300\n");
        require(aligned.size() == 1 && aligned.get(0).usedKiB() == 6);
        rejectsSwap("Filename Type Size Used Priority\n/x file 7 0 1\n/x file 7 0 1\n");
        rejectsSwap("Filename Type Size Used Priority\n/x other 7 0 1\n");
        rejectsSwap("Filename Type Size Used Priority\n/x file 7 8 1\n");
        Psi.Snapshot psi = Psi.parse("some avg10=0.1 total=45\nfull avg10=0.0 total=90\n");
        require(psi.someTotalMicros() == 45L);
        require(psi.fullTotalMicros() == 90L);
        require(Psi.pressurePercent(psi, Psi.parse("some total=55\nfull total=100090\n"),
                1_000_000L, true) == 10.0);
        require(Double.isNaN(Psi.pressurePercent(psi, psi, 1_000_000L, false)));
        require(Double.isNaN(Psi.pressurePercent(
                Psi.parse("full total=100\n"), Psi.parse("full total=90\n"),
                1_000_000L, true)));
        require(MemoryFacts.inspect("00200000") == MemoryFacts.Capability.BIT_PRESENT_ONLY);
        require(MemoryFacts.inspect("0000000000000000") == MemoryFacts.Capability.ABSENT);
        System.out.println("PASS: " + checked + " extended checks");
    }
}
