package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class CameraAdaptTest {

    private static final List<String> MAC_LOG = List.of(
            "[in#0 @ 0x7ab3014000] Selected framerate (29.970030) is not supported by the device.",
            "[in#0 @ 0x7ab3014000] Supported modes:",
            "[in#0 @ 0x7ab3014000]   640x480@[30.000030 30.000030]fps",
            "[in#0 @ 0x7ab3014000]   1280x720@[30.000030 30.000030]fps",
            "[in#0 @ 0x7ab3014000]   1552x1552@[30.000030 30.000030]fps",
            "[in#0 @ 0x7ab3014000]   1920x1080@[30.000030 30.000030]fps",
            "[in#0 @ 0x7ab3014000]   2704x1520@[30.000030 30.000030]fps",
            "[in#0 @ 0x7ab2c0c000] Error opening input: Input/output error");

    private static Camera camera(String inputOptions, int width, int height) {
        return new Camera(new Camera.Settings("avfoundation", "0", inputOptions, 15, true), width, height, width, height);
    }

    @Test
    void picksTheSmallestModeThatCoversTheVideo() {
        assertEquals("1920x1080", Camera.chooseMode(MAC_LOG, 1920, 1080)[0]);
        assertEquals("1280x720", Camera.chooseMode(MAC_LOG, 1200, 700)[0]);
        assertEquals("30.000030", Camera.chooseMode(MAC_LOG, 1200, 700)[1]);
    }

    @Test
    void picksTheLargestModeWhenNoneCovers() {
        assertEquals("2704x1520", Camera.chooseMode(MAC_LOG, 4000, 3000)[0]);
    }

    @Test
    void noModesMeansNothingToChoose() {
        assertNull(Camera.chooseMode(List.of("Error opening input"), 640, 480));
    }

    @Test
    void asksForTheCamerasOwnFramerateAndSize() {
        assertEquals(List.of("-framerate", "30.000030", "-video_size", "1920x1080"),
                camera("", 1920, 1080).fixesFor(MAC_LOG, List.of()));
    }

    @Test
    void leavesAlonePeopleWhoChoseTheirOwnOptions() {
        assertTrue(camera("-framerate 30", 1920, 1080).fixesFor(MAC_LOG, List.of()).isEmpty());
        assertTrue(camera("", 1920, 1080).fixesFor(MAC_LOG, List.of("-framerate", "30")).isEmpty());
    }

    @Test
    void choosesAPixelFormat() {
        List<String> log = List.of("[avfoundation @ 0x1] Selected pixel format (yuv420p) is not supported by the device.",
                "[avfoundation @ 0x1] Supported pixel formats:", "[avfoundation @ 0x1]   yuyv422",
                "[avfoundation @ 0x1]   nv12", "[avfoundation @ 0x1]   uyvy422", "Error opening input");
        assertEquals("uyvy422", Camera.choosePixelFormat(log));
        assertEquals(List.of("-pixel_format", "uyvy422"), camera("", 640, 480).fixesFor(log, List.of()));
    }

    @Test
    void doesNotRetryForUnrelatedFailures() {
        assertTrue(camera("", 640, 480).fixesFor(List.of("[in#0] Device or resource busy"), List.of()).isEmpty());
    }

    @Test
    void handlesTheMacPixelFormatMessage() {
        List<String> log = List.of(
                "[in#0 @ 0x74a1018000] Selected pixel format (yuv420p) is not supported by the input device.",
                "[in#0 @ 0x74a1018000] Supported pixel formats:", "[in#0 @ 0x74a1018000]   uyvy422",
                "[in#0 @ 0x74a1018000]   yuyv422", "[in#0 @ 0x74a1018000]   nv12", "[in#0 @ 0x74a1018000]   0rgb",
                "[in#0 @ 0x74a1018000]   bgr0");
        assertEquals(List.of("-pixel_format", "uyvy422"), camera("", 1920, 1080).fixesFor(log, List.of()));
    }
}
