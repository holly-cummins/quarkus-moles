package org.acme.controller;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Locale;

/**
 * Where the mouse pointer is on the screen, asked of the operating system through Java's Foreign Function and Memory
 * API, so the controller needs no GUI toolkit of its own. Positions are in the moles' coordinates: from the top left
 * of the main screen, in the units windows are placed in (points on macOS).
 */
interface Pointer {

    /** The pointer's x and y, or null if it can't be found just now. */
    double[] where();

    /** Says, the first time only, that the pointer couldn't be found, as the moles will just stay put. */
    static double[] failed(Throwable e, boolean[] said) {
        if (!said[0]) {
            said[0] = true;
            System.err.println("The moles can't follow the mouse, as finding the pointer failed: " + e);
        }
        return null;
    }

    /**
     * The pointer for this machine, or null, having said why, if there's no way to ask: an OS we don't know, or no
     * display to ask.
     */
    static Pointer forThisOs() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("mac")) {
                return new CoreGraphicsPointer();
            }
            if (os.contains("linux")) {
                return new X11Pointer();
            }
            System.err.println("The moles can't follow the mouse on " + os);
        } catch (RuntimeException | LinkageError e) {
            System.err.println("The moles can't follow the mouse: " + e.getMessage());
        }
        return null;
    }

    /** On macOS: the location of a new, empty CoreGraphics event, which is where the pointer is. */
    final class CoreGraphicsPointer implements Pointer {

        private static final StructLayout POINT = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"),
                JAVA_DOUBLE.withName("y"));
        private static final FunctionDescriptor POINTER_OF_POINTER = FunctionDescriptor.of(ADDRESS, ADDRESS);
        private static final FunctionDescriptor POINT_OF_POINTER = FunctionDescriptor.of(POINT, ADDRESS);
        private static final FunctionDescriptor VOID_OF_POINTER = FunctionDescriptor.ofVoid(ADDRESS);
        static final List<FunctionDescriptor> DOWNCALLS = List.of(POINTER_OF_POINTER, POINT_OF_POINTER,
                VOID_OF_POINTER);

        private final MethodHandle createEvent;
        private final MethodHandle location;
        private final MethodHandle release;
        private final MemorySegment point = Arena.ofAuto().allocate(POINT);
        private final SegmentAllocator reuse = (size, alignment) -> point;
        private final boolean[] said = new boolean[1];

        CoreGraphicsPointer() {
            Linker linker = Linker.nativeLinker();
            SymbolLookup coreGraphics = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", Arena.global());
            SymbolLookup coreFoundation = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", Arena.global());
            createEvent = linker.downcallHandle(coreGraphics.findOrThrow("CGEventCreate"), POINTER_OF_POINTER);
            location = linker.downcallHandle(coreGraphics.findOrThrow("CGEventGetLocation"), POINT_OF_POINTER);
            release = linker.downcallHandle(coreFoundation.findOrThrow("CFRelease"), VOID_OF_POINTER);
        }

        @Override
        public synchronized double[] where() {
            try {
                MemorySegment event = (MemorySegment) createEvent.invokeExact(MemorySegment.NULL);
                if (event.equals(MemorySegment.NULL)) {
                    return null;
                }
                MemorySegment at = (MemorySegment) location.invokeExact(reuse, event);
                release.invokeExact(event);
                return new double[] { at.get(JAVA_DOUBLE, 0), at.get(JAVA_DOUBLE, 8) };
            } catch (Throwable e) {
                return Pointer.failed(e, said);
            }
        }
    }

    /** On Linux: {@code XQueryPointer} on the root window, over a connection of the controller's own. */
    final class X11Pointer implements Pointer {

        private static final FunctionDescriptor POINTER_OF_POINTER = FunctionDescriptor.of(ADDRESS, ADDRESS);
        private static final FunctionDescriptor LONG_OF_POINTER = FunctionDescriptor.of(JAVA_LONG, ADDRESS);
        private static final FunctionDescriptor QUERY_POINTER = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG,
                ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS);
        static final List<FunctionDescriptor> DOWNCALLS = List.of(POINTER_OF_POINTER, LONG_OF_POINTER,
                QUERY_POINTER);

        private final MethodHandle queryPointer;
        private final MemorySegment display;
        private final long root;
        private final MemorySegment results = Arena.ofAuto().allocate(8 * 8);
        private final boolean[] said = new boolean[1];

        X11Pointer() {
            Linker linker = Linker.nativeLinker();
            SymbolLookup libX11 = SymbolLookup.libraryLookup("libX11.so.6", Arena.global());
            try {
                display = (MemorySegment) linker.downcallHandle(libX11.findOrThrow("XOpenDisplay"),
                        POINTER_OF_POINTER).invokeExact(MemorySegment.NULL);
                if (display.equals(MemorySegment.NULL)) {
                    throw new IllegalStateException("can't open the X display " + System.getenv("DISPLAY"));
                }
                root = (long) linker.downcallHandle(libX11.findOrThrow("XDefaultRootWindow"), LONG_OF_POINTER)
                        .invokeExact(display);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException(e);
            }
            queryPointer = linker.downcallHandle(libX11.findOrThrow("XQueryPointer"), QUERY_POINTER);
        }

        @Override
        public synchronized double[] where() {
            try {
                // Window root and child (longs), then int root x and y, window x and y, and the button mask
                int found = (int) queryPointer.invokeExact(display, root, results, results.asSlice(8),
                        results.asSlice(16), results.asSlice(20), results.asSlice(24), results.asSlice(28),
                        results.asSlice(32));
                return found == 0 ? null
                        : new double[] { results.get(JAVA_INT, 16), results.get(JAVA_INT, 20) };
            } catch (Throwable e) {
                return Pointer.failed(e, said);
            }
        }
    }
}
