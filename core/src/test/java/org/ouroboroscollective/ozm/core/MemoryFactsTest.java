package org.ouroboroscollective.ozm.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class MemoryFactsTest {
    private static final String MEM =
            "MemTotal: 10 kB\nMemAvailable: 4 kB\nSwapTotal: 5 kB\nSwapFree: 1 kB\n";

    @Test public void parsesAndDerivesUsedSwap() {
        MemoryFacts.Snapshot value = MemoryFacts.parseMeminfo(MEM);
        assertEquals(4096L, value.usedSwapBytes());
        assertFalse(value.aboveFourGiB());
    }

    @Test public void thresholdIsStrictlyAboveFourGiB() {
        assertFalse(new MemoryFacts.Snapshot(1, 0, 4 * MemoryFacts.GIB, 0).aboveFourGiB());
        assertTrue(new MemoryFacts.Snapshot(1, 0, 4 * MemoryFacts.GIB + 1, 0).aboveFourGiB());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsDuplicateFields() {
        MemoryFacts.parseMeminfo(MEM + "SwapFree: 1 kB\n");
    }

    @Test public void capabilityBitIsNotAuthorization() {
        assertEquals(MemoryFacts.Capability.BIT_PRESENT_ONLY,
                MemoryFacts.inspect("0000000000200000"));
        assertEquals(MemoryFacts.Capability.ABSENT, MemoryFacts.inspect("0"));
        assertEquals(MemoryFacts.Capability.UNKNOWN, MemoryFacts.inspect("xyz"));
    }

    @Test public void comparisonRequiresBinding() {
        MemoryFacts.Snapshot value = MemoryFacts.parseMeminfo(MEM);
        assertEquals(MemoryFacts.Readback.UNKNOWN,
                MemoryFacts.compare(value, value, false));
        assertEquals(MemoryFacts.Readback.UNCHANGED,
                MemoryFacts.compare(value, value, true));
    }
}
