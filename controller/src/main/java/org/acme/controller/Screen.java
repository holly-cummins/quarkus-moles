package org.acme.controller;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.util.List;
import java.util.Locale;

/**
 * The size of the main screen, asked of the operating system through Java's Foreign Function and Memory API, like
 * {@link Pointer}, so a laptop, a big monitor or a projector each get a grid that fits them. In the units windows are
 * placed in: points on macOS, pixels on Linux.
 */
final class Screen {

    /** What to assume when the screen can't be asked. */
    /** Where a CGRect keeps its width and height: after the origin's two doubles, and then the width's. */
    private static final long CG_RECT_WIDTH_OFFSET = 16;
    private static final long CG_RECT_HEIGHT_OFFSET = 24;
    static final int[] FALLBACK = { 1920, 1080 };

    private static final StructLayout RECT = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"),
            JAVA_DOUBLE.withName("y"), JAVA_DOUBLE.withName("width"), JAVA_DOUBLE.withName("height"));
    private static final FunctionDescriptor INT_OF_NOTHING = FunctionDescriptor.of(JAVA_INT);
    private static final FunctionDescriptor RECT_OF_INT = FunctionDescriptor.of(RECT, JAVA_INT);
    private static final FunctionDescriptor POINTER_OF_POINTER = FunctionDescriptor.of(ADDRESS, ADDRESS);
    private static final FunctionDescriptor INT_OF_POINTER = FunctionDescriptor.of(JAVA_INT, ADDRESS);
    private static final FunctionDescriptor INT_OF_POINTER_AND_INT = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT);
    static final List<FunctionDescriptor> DOWNCALLS = List.of(INT_OF_NOTHING, RECT_OF_INT, POINTER_OF_POINTER,
            INT_OF_POINTER, INT_OF_POINTER_AND_INT);

    private Screen() {
    }

    /** The main screen's width and height, or the fallback, having said why, if it can't be found. */
    static int[] size() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("mac")) {
                return coreGraphics();
            }
            if (os.contains("linux")) {
                return x11();
            }
            System.err.printf("Can't find the screen size on %s, so assuming %dx%d (--screen-width, --screen-height)%n",
                    os, FALLBACK[0], FALLBACK[1]);
        } catch (Throwable e) {
            System.err.printf("Can't find the screen size, so assuming %dx%d (--screen-width, --screen-height): %s%n",
                    FALLBACK[0], FALLBACK[1], e.getMessage());
        }
        return FALLBACK.clone();
    }

    /** On macOS: the bounds of the main display, the one with the menu bar, in points. */
    private static int[] coreGraphics() throws Throwable {
        Linker linker = Linker.nativeLinker();
        SymbolLookup coreGraphics = SymbolLookup.libraryLookup(
                "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", Arena.global());
        int display = (int) linker.downcallHandle(coreGraphics.findOrThrow("CGMainDisplayID"), INT_OF_NOTHING)
                .invokeExact();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment bounds = (MemorySegment) linker.downcallHandle(coreGraphics.findOrThrow("CGDisplayBounds"),
                    RECT_OF_INT).invokeExact((SegmentAllocator) arena, display);
            return checked((int) bounds.get(JAVA_DOUBLE, CG_RECT_WIDTH_OFFSET), (int) bounds.get(JAVA_DOUBLE, CG_RECT_HEIGHT_OFFSET));
        }
    }

    /** On Linux: the default screen of the X display. */
    private static int[] x11() throws Throwable {
        Linker linker = Linker.nativeLinker();
        SymbolLookup libX11 = SymbolLookup.libraryLookup("libX11.so.6", Arena.global());
        MemorySegment display = (MemorySegment) linker.downcallHandle(libX11.findOrThrow("XOpenDisplay"),
                POINTER_OF_POINTER).invokeExact(MemorySegment.NULL);
        if (display.equals(MemorySegment.NULL)) {
            throw new IllegalStateException("can't open the X display " + System.getenv("DISPLAY"));
        }
        try {
            int screen = (int) linker.downcallHandle(libX11.findOrThrow("XDefaultScreen"), INT_OF_POINTER)
                    .invokeExact(display);
            int width = (int) linker.downcallHandle(libX11.findOrThrow("XDisplayWidth"), INT_OF_POINTER_AND_INT)
                    .invokeExact(display, screen);
            int height = (int) linker.downcallHandle(libX11.findOrThrow("XDisplayHeight"), INT_OF_POINTER_AND_INT)
                    .invokeExact(display, screen);
            return checked(width, height);
        } finally {
            int ignored = (int) linker.downcallHandle(libX11.findOrThrow("XCloseDisplay"), INT_OF_POINTER)
                    .invokeExact(display);
        }
    }

    private static int[] checked(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalStateException("the screen says it's " + width + "x" + height);
        }
        return new int[] { width, height };
    }
}
