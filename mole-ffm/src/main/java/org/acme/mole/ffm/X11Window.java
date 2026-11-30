package org.acme.mole.ffm;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * A window on Linux, through Xlib. The window's background is a pixel value the X server fills by itself, so the mole
 * never draws: a new colour is a new background and a request to clear the window to it.
 */
final class X11Window implements NativeWindow {

    // The shapes of the calls below. Window, Atom and the masks are C longs, 64 bits on 64-bit Linux.
    private static final FunctionDescriptor INT = FunctionDescriptor.of(JAVA_INT);
    private static final FunctionDescriptor POINTER_OF_POINTER = FunctionDescriptor.of(ADDRESS, ADDRESS);
    private static final FunctionDescriptor INT_OF_POINTER = FunctionDescriptor.of(JAVA_INT, ADDRESS);
    private static final FunctionDescriptor LONG_OF_POINTER_INT = FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT);
    private static final FunctionDescriptor CREATE_WINDOW = FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG,
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG);
    private static final FunctionDescriptor INTERN_ATOM = FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS, JAVA_INT);
    private static final FunctionDescriptor CHANGE_PROPERTY = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG,
            JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT);
    private static final FunctionDescriptor INT_OF_POINTER_LONG = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG);
    private static final FunctionDescriptor INT_OF_POINTER_LONG_LONG = FunctionDescriptor.of(JAVA_INT, ADDRESS,
            JAVA_LONG, JAVA_LONG);
    private static final FunctionDescriptor INT_OF_POINTER_LONG_POINTER = FunctionDescriptor.of(JAVA_INT, ADDRESS,
            JAVA_LONG, ADDRESS);
    private static final FunctionDescriptor INT_OF_POINTER_POINTER = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS);
    private static final FunctionDescriptor MOVE_WINDOW = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT,
            JAVA_INT);

    static final List<FunctionDescriptor> DOWNCALLS = List.of(INT, POINTER_OF_POINTER, INT_OF_POINTER,
            LONG_OF_POINTER_INT, CREATE_WINDOW, INTERN_ATOM, CHANGE_PROPERTY, INT_OF_POINTER_LONG,
            INT_OF_POINTER_LONG_LONG, INT_OF_POINTER_LONG_POINTER, INT_OF_POINTER_POINTER, MOVE_WINDOW);

    private static final int OUTLINE_WIDTH = 1;
    /** A dark brown that reads as an edge against most colours. */
    private static final int OUTLINE_COLOUR = 0x2B1A0B;
    private static final long XA_ATOM = 4;
    private static final int PROP_MODE_REPLACE = 0;
    private static final long STRUCTURE_NOTIFY_MASK = 1L << 17;
    private static final int MAP_NOTIFY = 19;
    /** XSizeHints flags: the position and size are the user's, so the window manager keeps them. */
    private static final long US_POSITION = 1;
    private static final long US_SIZE = 2;
    /** An XEvent is a union of 24 longs. */
    private static final long EVENT_SIZE = 24 * 8;

    private final Arena arena = Arena.ofAuto();
    private final Linker linker = Linker.nativeLinker();
    private final SymbolLookup libX11 = SymbolLookup.libraryLookup("libX11.so.6", Arena.global());
    private final MethodHandle xSetWindowBackground;
    private final MethodHandle xClearWindow;
    private final MethodHandle xFlush;
    private final MethodHandle xMoveWindow;
    private final CountDownLatch closed = new CountDownLatch(1);
    private MemorySegment display;
    private long window;
    private int x;
    private int y;

    X11Window() {
        xSetWindowBackground = xlib("XSetWindowBackground", INT_OF_POINTER_LONG_LONG);
        xClearWindow = xlib("XClearWindow", INT_OF_POINTER_LONG);
        xFlush = xlib("XFlush", INT_OF_POINTER);
        xMoveWindow = xlib("XMoveWindow", MOVE_WINDOW);
    }

    private MethodHandle xlib(String function, FunctionDescriptor shape) {
        return linker.downcallHandle(libX11.findOrThrow(function), shape);
    }

    @Override
    public void open(int x, int y, int width, int height, Style style, String title, int colour) {
        // Shadows are up to the compositor, if there is one; X11 has no way to ask for one. An outline is the
        // window's own border, which X draws outside the window, so the window shrinks to make room for it.
        int outline = style.outline() ? OUTLINE_WIDTH : 0;
        this.x = x;
        this.y = y;
        try {
            // Colours change on the websocket's thread while this one waits
            int threads = (int) xlib("XInitThreads", INT).invokeExact();
            if (threads == 0) {
                throw new IllegalStateException("Xlib can't be used from more than one thread here");
            }
            display = (MemorySegment) xlib("XOpenDisplay", POINTER_OF_POINTER).invokeExact(MemorySegment.NULL);
            if (display.equals(MemorySegment.NULL)) {
                throw new IllegalStateException("Can't open the X display " + System.getenv("DISPLAY"));
            }
            int screen = (int) xlib("XDefaultScreen", INT_OF_POINTER).invokeExact(display);
            long root = (long) xlib("XRootWindow", LONG_OF_POINTER_INT).invokeExact(display, screen);
            window = (long) xlib("XCreateSimpleWindow", CREATE_WINDOW).invokeExact(display, root, x, y,
                    width - 2 * outline, height - 2 * outline, outline, pixel(OUTLINE_COLOUR), pixel(colour));

            // Keep the position and size asked for. XSizeHints: long flags, then int x, y, width, height, and more.
            MemorySegment hints = arena.allocate(80);
            hints.set(JAVA_LONG, 0, US_POSITION | US_SIZE);
            hints.set(JAVA_INT, 8, x);
            hints.set(JAVA_INT, 12, y);
            hints.set(JAVA_INT, 16, width);
            hints.set(JAVA_INT, 20, height);
            int ignored = (int) xlib("XSetWMNormalHints", INT_OF_POINTER_LONG_POINTER).invokeExact(display,
                    window, hints);
            if (style.borderless()) {
                // No title bar or frame: Motif window manager hints, which most window managers follow. The flags say
                // only the decorations are given, and they are none.
                long motifHints = atom("_MOTIF_WM_HINTS");
                MemorySegment noDecorations = arena.allocate(JAVA_LONG, 5);
                noDecorations.setAtIndex(JAVA_LONG, 0, 2);
                ignored = changeProperty(motifHints, motifHints, noDecorations, 5);
            }
            // Above other windows
            MemorySegment above = arena.allocate(JAVA_LONG);
            above.set(JAVA_LONG, 0, atom("_NET_WM_STATE_ABOVE"));
            ignored = changeProperty(atom("_NET_WM_STATE"), XA_ATOM, above, 1);
            ignored = (int) xlib("XStoreName", INT_OF_POINTER_LONG_POINTER).invokeExact(display, window,
                    arena.allocateFrom(title));

            // Show it, and wait until the X server says it is on the screen
            ignored = (int) xlib("XSelectInput", INT_OF_POINTER_LONG_LONG).invokeExact(display, window,
                    STRUCTURE_NOTIFY_MASK);
            ignored = (int) xlib("XMapWindow", INT_OF_POINTER_LONG).invokeExact(display, window);
            MethodHandle xNextEvent = xlib("XNextEvent", INT_OF_POINTER_POINTER);
            MemorySegment event = arena.allocate(EVENT_SIZE);
            do {
                ignored = (int) xNextEvent.invokeExact(display, event);
            } while (event.get(JAVA_INT, 0) != MAP_NOTIFY);
            // No more events: the X server repaints the background by itself
            ignored = (int) xlib("XSelectInput", INT_OF_POINTER_LONG_LONG).invokeExact(display, window, 0L);
            ignored = (int) xFlush.invokeExact(display);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    private long atom(String name) throws Throwable {
        return (long) xlib("XInternAtom", INTERN_ATOM).invokeExact(display, arena.allocateFrom(name), 0);
    }

    /** Sets a property of 32-bit items, which Xlib passes as C longs. */
    private int changeProperty(long property, long type, MemorySegment items, int count) throws Throwable {
        return (int) xlib("XChangeProperty", CHANGE_PROPERTY).invokeExact(display, window, property, type, 32,
                PROP_MODE_REPLACE, items, count);
    }

    /** The pixel value of a colour, for the usual 24-bit TrueColor visual. */
    private static long pixel(int rgb) {
        return rgb & 0xFFFFFFL;
    }

    @Override
    public void setColour(int rgb) {
        try {
            int ignored = (int) xSetWindowBackground.invokeExact(display, window, pixel(rgb));
            ignored = (int) xClearWindow.invokeExact(display, window);
            ignored = (int) xFlush.invokeExact(display);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void offset(int dx, int dy) {
        try {
            int ignored = (int) xMoveWindow.invokeExact(display, window, x + dx, y + dy);
            ignored = (int) xFlush.invokeExact(display);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        // The connection to the X server closes as the process exits, and the window goes with it
        closed.countDown();
    }

    @Override
    public void run() {
        try {
            closed.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
