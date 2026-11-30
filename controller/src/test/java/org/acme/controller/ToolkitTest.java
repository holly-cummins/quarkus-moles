package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ToolkitTest {

    @Test
    void onlyAwtMolesWaitForEveryoneBeforeTheVideoStarts() {
        assertTrue(Toolkit.AWT.holdsVideoUntilAllUp());
        assertFalse(Toolkit.SWT.holdsVideoUntilAllUp());
        assertFalse(Toolkit.FFM.holdsVideoUntilAllUp());
    }
}
