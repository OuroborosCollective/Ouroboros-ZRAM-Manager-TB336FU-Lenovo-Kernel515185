package org.ouroboroscollective.ozm.core;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CoreParsersTest {
    @Test public void alignedSwapHeaderAndRowsAreParsedWithoutPaths() {
        List<SwapAreas.Area> areas = SwapAreas.parse(
                "Filename   Type       Size   Used   Priority\n"
                + "  /dev/block/zram0   partition   8   6   300\n"
                + "  /private/file   file   7   3   -2\n");
        assertEquals(2, areas.size());
        assertTrue(areas.get(0).zram());
        assertFalse(areas.get(1).zram());
        assertEquals(-2, areas.get(1).priority());
        assertFalse(areas.toString().contains("private"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void swapUsedCannotExceedSize() {
        SwapAreas.parse("Filename Type Size Used Priority\n/x file 7 8 1\n");
    }

    @Test public void psiPressureRequiresContinuousWindow() {
        Psi.Snapshot before = Psi.parse("some total=45\nfull total=90\n");
        Psi.Snapshot after = Psi.parse("some total=55\nfull total=100090\n");
        assertEquals(10.0, Psi.pressurePercent(before, after, 1_000_000, true), 0.0);
        assertTrue(Double.isNaN(Psi.pressurePercent(before, after, 1_000_000, false)));
        assertTrue(Double.isNaN(Psi.pressurePercent(after, before, 1_000_000, true)));
    }
}
