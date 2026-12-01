package org.acme.controller;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Locale;

/**
 * Whether the Escape key is down, wherever the keyboard focus is, asked of the operating system through Java's Foreign
 * Function and Memory API. It is the way out when the moles cover the terminal: the moles never take the keyboard
 * focus, so Escape can't be heard by a mole, but the controller can ask the operating system about the key directly.
 */
interface EscapeKey {

    /** Whether Escape is down just now; false if it can't be told. */
    boolean down();

    /**
     * The Escape key for this machine, or null, having said why, if there's no way to ask: an OS we don't know, or no
     * display to ask.
     */
    static EscapeKey forThisOs() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("mac")) {
                return new CoreGraphicsKey();
            }
            if (os.contains("linux")) {
                return new X11Key();
            }
            System.err.println("Escape won't stop the moles on " + os + "; use Ctrl-C in the terminal");
        } catch (RuntimeException | LinkageError e) {
            System.err.println("Escape won't stop the moles: " + e.getMessage());
        }
        return null;
    }

    /** On macOS: whether the key is down in the session's combined state, which needs no window to have the focus. */
    final class CoreGraphicsKey implements EscapeKey {

        /** kCGEventSourceStateCombinedSessionState */
        private static final int COMBINED_SESSION_STATE = 0;
        /** kVK_Escape */
        private static final short ESCAPE = 0x35;
        private static final FunctionDescriptor KEY_STATE = FunctionDescriptor.of(JAVA_BOOLEAN, JAVA_INT, JAVA_SHORT);
        static final List<FunctionDescriptor> DOWNCALLS = List.of(KEY_STATE);

        private final MethodHandle keyState;

        CoreGraphicsKey() {
            SymbolLookup coreGraphics = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", Arena.global());
            keyState = Linker.nativeLinker().downcallHandle(coreGraphics.findOrThrow("CGEventSourceKeyState"),
                    KEY_STATE);
        }

        @Override
        public boolean down() {
            try {
                return (boolean) keyState.invokeExact(COMBINED_SESSION_STATE, ESCAPE);
            } catch (Throwable e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** On Linux: {@code XQueryKeymap}, over a connection of the controller's own, which lists every key that is down. */
    final class X11Key implements EscapeKey {

        /** XK_Escape */
        private static final long ESCAPE_KEYSYM = 0xff1b;
        private static final FunctionDescriptor POINTER_OF_POINTER = FunctionDescriptor.of(ADDRESS, ADDRESS);
        private static final FunctionDescriptor KEYSYM_TO_KEYCODE = FunctionDescriptor.of(JAVA_BYTE, ADDRESS,
                JAVA_LONG);
        private static final FunctionDescriptor QUERY_KEYMAP = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS);
        static final List<FunctionDescriptor> DOWNCALLS = List.of(POINTER_OF_POINTER, KEYSYM_TO_KEYCODE,
                QUERY_KEYMAP);

        private final MethodHandle queryKeymap;
        private final MemorySegment display;
        private final int keycode;
        /** 32 bytes, a bit for each of 256 keycodes */
        private final MemorySegment keys = Arena.ofAuto().allocate(32);

        X11Key() {
            Linker linker = Linker.nativeLinker();
            SymbolLookup libX11 = SymbolLookup.libraryLookup("libX11.so.6", Arena.global());
            try {
                display = (MemorySegment) linker.downcallHandle(libX11.findOrThrow("XOpenDisplay"),
                        POINTER_OF_POINTER).invokeExact(MemorySegment.NULL);
                if (display.equals(MemorySegment.NULL)) {
                    throw new IllegalStateException("can't open the X display " + System.getenv("DISPLAY"));
                }
                keycode = Byte.toUnsignedInt((byte) linker.downcallHandle(libX11.findOrThrow("XKeysymToKeycode"),
                        KEYSYM_TO_KEYCODE).invokeExact(display, ESCAPE_KEYSYM));
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException(e);
            }
            if (keycode == 0) {
                throw new IllegalStateException("this keyboard has no Escape key");
            }
            queryKeymap = linker.downcallHandle(libX11.findOrThrow("XQueryKeymap"), QUERY_KEYMAP);
        }

        @Override
        public synchronized boolean down() {
            try {
                int ignored = (int) queryKeymap.invokeExact(display, keys);
                return (keys.get(JAVA_BYTE, keycode / 8) & (1 << (keycode % 8))) != 0;
            } catch (Throwable e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
