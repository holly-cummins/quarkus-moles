package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ToolkitTest {

    @Test
    void onlyMolesWithTheirOwnGpuPipelineWaitForEveryoneBeforeTheVideoStarts() {
        assertTrue(Toolkit.AWT.holdsVideoUntilAllUp());
        assertTrue(Toolkit.SWING.holdsVideoUntilAllUp());
        assertTrue(Toolkit.JAVAFX.holdsVideoUntilAllUp());
        assertFalse(Toolkit.SWT.holdsVideoUntilAllUp());
        assertFalse(Toolkit.FFM.holdsVideoUntilAllUp());
    }

    @Test
    void onlySwtAndFfmNeedTheFirstThreadOnAMac() {
        assertTrue(Toolkit.SWT.needsFirstThreadOnMac());
        assertTrue(Toolkit.FFM.needsFirstThreadOnMac());
        assertFalse(Toolkit.AWT.needsFirstThreadOnMac());
        assertFalse(Toolkit.SWING.needsFirstThreadOnMac());
        assertFalse(Toolkit.JAVAFX.needsFirstThreadOnMac());
    }

    @Test
    void awtSwingAndJavaFxGetTheSlowerFrameRate() {
        assertEquals(15, Toolkit.SWING.defaultCameraFps());
        assertEquals(15, Toolkit.JAVAFX.defaultCameraFps());
        assertEquals(30, Toolkit.SWT.defaultCameraFps());
    }
}
