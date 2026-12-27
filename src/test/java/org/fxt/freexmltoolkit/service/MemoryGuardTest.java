package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MemoryGuardTest {

    @Test
    void theGuardReadsAShareOfTheHeap() {
        double share = MemoryGuard.liveShare();
        assertTrue(share >= 0 && share <= 1, "share " + share);
    }
}
