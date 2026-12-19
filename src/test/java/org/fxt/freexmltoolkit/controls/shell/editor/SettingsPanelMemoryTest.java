package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SettingsPanelMemoryTest {

    @Test
    void labels() {
        assertEquals("Automatic", SettingsPanel.memoryLabel(0));
        assertEquals("8 GB", SettingsPanel.memoryLabel(8192));
        assertEquals("10000 MB", SettingsPanel.memoryLabel(10000));
    }

    @Test
    void sliderPositionsMapToWholeGigabytes() {
        assertEquals(0, SettingsPanel.memoryMbAt(0));
        assertEquals(0, SettingsPanel.memoryMbAt(0.4));
        assertEquals(1024, SettingsPanel.memoryMbAt(1));
        assertEquals(8192, SettingsPanel.memoryMbAt(7.6));

        assertEquals(0, SettingsPanel.memoryPosition(0, 16));
        assertEquals(8, SettingsPanel.memoryPosition(8192, 16));
        assertEquals(10, SettingsPanel.memoryPosition(10000, 16)); // hand-edited value: nearest GB
        assertEquals(16, SettingsPanel.memoryPosition(65536, 16)); // more than installed: capped
        assertEquals(1, SettingsPanel.memoryPosition(1024, 16));
    }

    @Test
    void largeHeapWarningFromThirtyTwoGigabytes() {
        assertFalse(SettingsPanel.largeHeapHintNeeded(0), "Automatic stays below 32 GB");
        assertFalse(SettingsPanel.largeHeapHintNeeded(SettingsPanel.memoryMbAt(31)));
        assertTrue(SettingsPanel.largeHeapHintNeeded(SettingsPanel.memoryMbAt(32)));
        assertTrue(SettingsPanel.largeHeapHintNeeded(SettingsPanel.memoryMbAt(60)));
    }

    @Test
    void sliderRangeFollowsInstalledMemory() {
        assertEquals(15, SettingsPanel.memoryMaxGb(15_900));
        assertEquals(64, SettingsPanel.memoryMaxGb(-1));
        assertEquals(1, SettingsPanel.memoryMaxGb(512));
        assertEquals(1, SettingsPanel.memoryTickUnit(6));
        assertEquals(2, SettingsPanel.memoryTickUnit(8));
        assertEquals(4, SettingsPanel.memoryTickUnit(16));
        assertEquals(8, SettingsPanel.memoryTickUnit(32));
        assertEquals(16, SettingsPanel.memoryTickUnit(64));
    }
}
