package org.acme.mole.ffm;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemoryLayout.PathElement;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.List;

/**
 * A window on macOS, through AppKit: a borderless (or titled) {@code NSWindow} whose background colour AppKit fills by
 * itself, so the mole never draws, and makes no Metal pipeline of its own as Java2D does.
 * <p>
 * Objective-C methods are called through {@code objc_msgSend}, which takes the receiver and the selector, then the
 * method's own arguments, and has to be called with the exact C signature of the method; so there is one downcall
 * handle for each signature used. AppKit wants its windows used only from the process's first thread, the one that
 * {@link #open opens} and {@link #run runs} the window; colours from the websocket's thread are passed to it with
 * {@code performSelectorOnMainThread:}. That can only pass an object, and moving a window takes a point, a struct, so a
 * move is wrapped in an {@code NSInvocation}, which is an object, and the first thread is asked to invoke it.
 */
final class AppKitWindow implements NativeWindow {

    /** NSPoint: x and y, as CGFloats. */
    private static final StructLayout POINT = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"),
            JAVA_DOUBLE.withName("y"));
    /** NSRect: origin x and y, then width and height, as CGFloats, which are doubles on 64-bit macOS. */
    private static final StructLayout RECT = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"),
            JAVA_DOUBLE.withName("y"), JAVA_DOUBLE.withName("width"), JAVA_DOUBLE.withName("height"));

    // C functions
    private static final FunctionDescriptor POINTER = FunctionDescriptor.of(ADDRESS);
    private static final FunctionDescriptor POINTER_OF_POINTER = FunctionDescriptor.of(ADDRESS, ADDRESS);
    private static final FunctionDescriptor VOID_OF_POINTER = FunctionDescriptor.ofVoid(ADDRESS);
    private static final FunctionDescriptor INT = FunctionDescriptor.of(JAVA_INT);
    private static final FunctionDescriptor RECT_OF_INT = FunctionDescriptor.of(RECT, JAVA_INT);
    private static final FunctionDescriptor POINTER_OF_COLOUR = FunctionDescriptor.of(ADDRESS, JAVA_DOUBLE,
            JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);

    // objc_msgSend, one for each method signature: receiver and selector first
    private static final FunctionDescriptor SEND = FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS);
    private static final FunctionDescriptor SEND_VOID = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS);
    private static final FunctionDescriptor SEND_LONG = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_LONG);
    private static final FunctionDescriptor SEND_BOOL = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_BOOLEAN);
    private static final FunctionDescriptor SEND_DOUBLE = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_DOUBLE);
    private static final FunctionDescriptor SEND_OBJECT = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS);
    private static final FunctionDescriptor SEND_STRING = FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS);
    private static final FunctionDescriptor SEND_COLOUR = FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS,
            JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);
    private static final FunctionDescriptor SEND_INIT_WINDOW = FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, RECT,
            JAVA_LONG, JAVA_LONG, JAVA_BOOLEAN);
    private static final FunctionDescriptor SEND_ON_MAIN_THREAD = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS,
            ADDRESS, JAVA_BOOLEAN);
    private static final FunctionDescriptor SEND_DETACH_THREAD = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS,
            ADDRESS, ADDRESS);
    private static final FunctionDescriptor SEND_FOR_OBJECT = FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS);
    private static final FunctionDescriptor SEND_ARGUMENT = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS,
            JAVA_LONG);

    static final List<FunctionDescriptor> DOWNCALLS = List.of(POINTER, POINTER_OF_POINTER, VOID_OF_POINTER, INT,
            RECT_OF_INT, POINTER_OF_COLOUR, SEND, SEND_VOID, SEND_LONG, SEND_BOOL, SEND_DOUBLE, SEND_OBJECT, SEND_STRING, SEND_COLOUR,
            SEND_INIT_WINDOW, SEND_ON_MAIN_THREAD, SEND_DETACH_THREAD, SEND_FOR_OBJECT, SEND_ARGUMENT);

    /** NSApplicationActivationPolicyAccessory: no Dock icon or menu bar, but its windows show and take clicks. */
    private static final long ACCESSORY = 1;
    private static final long BORDERLESS = 0;
    /** NSWindowStyleMaskTitled, Closable and Miniaturizable: a title bar with its usual buttons. */
    private static final long TITLED = 1 | 2 | 4;
    private static final long BACKING_BUFFERED = 2;
    /** NSFloatingWindowLevel: above other apps' windows. */
    private static final long FLOATING = 3;
    private static final double OUTLINE_WIDTH = 1;
    /** Translucent black, so the outline is a darker shade of whatever colour the mole shows. */
    private static final double OUTLINE_OPACITY = 0.45;

    private final Arena arena = Arena.ofAuto();
    private final Linker linker = Linker.nativeLinker();
    private final SymbolLookup objc = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global());
    private final SymbolLookup appKit = SymbolLookup
            .libraryLookup("/System/Library/Frameworks/AppKit.framework/AppKit", Arena.global());
    private final SymbolLookup coreGraphics = SymbolLookup
            .libraryLookup("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", Arena.global());

    private final MethodHandle getClass = c(objc, "objc_getClass", POINTER_OF_POINTER);
    private final MethodHandle registerSelector = c(objc, "sel_registerName", POINTER_OF_POINTER);
    private final MethodHandle poolPush = c(objc, "objc_autoreleasePoolPush", POINTER);
    private final MethodHandle poolPop = c(objc, "objc_autoreleasePoolPop", VOID_OF_POINTER);
    private final MemorySegment msgSend = objc.findOrThrow("objc_msgSend");
    private final MethodHandle send = linker.downcallHandle(msgSend, SEND);
    private final MethodHandle sendVoid = linker.downcallHandle(msgSend, SEND_VOID);
    private final MethodHandle sendLong = linker.downcallHandle(msgSend, SEND_LONG);
    private final MethodHandle sendBool = linker.downcallHandle(msgSend, SEND_BOOL);
    private final MethodHandle sendObject = linker.downcallHandle(msgSend, SEND_OBJECT);
    private final MethodHandle sendColour = linker.downcallHandle(msgSend, SEND_COLOUR);
    private final MethodHandle sendOnMainThread = linker.downcallHandle(msgSend, SEND_ON_MAIN_THREAD);
    private final MethodHandle sendForObject = linker.downcallHandle(msgSend, SEND_FOR_OBJECT);
    private final MethodHandle sendArgument = linker.downcallHandle(msgSend, SEND_ARGUMENT);

    private final MemorySegment nsColor;
    private final MemorySegment colorWithSrgb;
    private final MemorySegment performOnMainThread;
    private final MemorySegment setBackgroundColor;
    private final MemorySegment display;
    private final MemorySegment terminate;
    private final MemorySegment nsInvocation;
    private final MemorySegment invocationWithSignature;
    private final MemorySegment setTarget;
    private final MemorySegment setSelector;
    private final MemorySegment setArgument;
    private final MemorySegment retainArguments;
    private final MemorySegment invoke;
    private final MemorySegment setFrameOrigin;
    /** The window's origin as it opened, in AppKit's coordinates, from the bottom left. */
    private double originX;
    private double originY;
    private MemorySegment moveSignature;
    private MemorySegment application;
    private MemorySegment window;

    AppKitWindow() {
        if (appKit.find("NSApp").isEmpty()) {
            throw new IllegalStateException("AppKit didn't load");
        }
        try {
            nsColor = objcClass("NSColor");
            colorWithSrgb = selector("colorWithSRGBRed:green:blue:alpha:");
            performOnMainThread = selector("performSelectorOnMainThread:withObject:waitUntilDone:");
            setBackgroundColor = selector("setBackgroundColor:");
            display = selector("display");
            terminate = selector("terminate:");
            nsInvocation = objcClass("NSInvocation");
            invocationWithSignature = selector("invocationWithMethodSignature:");
            setTarget = selector("setTarget:");
            setSelector = selector("setSelector:");
            setArgument = selector("setArgument:atIndex:");
            retainArguments = selector("retainArguments");
            invoke = selector("invoke");
            setFrameOrigin = selector("setFrameOrigin:");
        } catch (Throwable e) {
            throw failed(e);
        }
    }

    private MethodHandle c(SymbolLookup library, String function, FunctionDescriptor shape) {
        return linker.downcallHandle(library.findOrThrow(function), shape);
    }

    @Override
    public void open(int x, int y, int width, int height, Style style, String title, int colour) {
        boolean borderless = style.borderless();
        try {
            MemorySegment pool = (MemorySegment) poolPush.invokeExact();
            // Cocoa only guards itself for threads other than the first once an NSThread has started; colours
            // arrive on Java's threads, which aren't NSThreads. Start one that does nothing.
            MemorySegment nsObject = objcClass("NSObject");
            linker.downcallHandle(msgSend, SEND_DETACH_THREAD).invokeExact(objcClass("NSThread"),
                    selector("detachNewThreadSelector:toTarget:withObject:"), selector("self"), nsObject,
                    MemorySegment.NULL);

            application = (MemorySegment) send.invokeExact(objcClass("NSApplication"), selector("sharedApplication"));
            sendLong.invokeExact(application, selector("setActivationPolicy:"), ACCESSORY);
            sendVoid.invokeExact(application, selector("finishLaunching"));

            // AppKit measures from the bottom of the main screen, AWT from the top
            int mainDisplay = (int) c(coreGraphics, "CGMainDisplayID", INT).invokeExact();
            MemorySegment screen = (MemorySegment) c(coreGraphics, "CGDisplayBounds", RECT_OF_INT)
                    .invokeExact((SegmentAllocator) arena, mainDisplay);
            double screenHeight = screen.get(JAVA_DOUBLE, RECT.byteOffset(PathElement.groupElement("height")));
            MemorySegment frame = arena.allocate(RECT);
            frame.set(JAVA_DOUBLE, 0, x);
            frame.set(JAVA_DOUBLE, 8, screenHeight - y - height);
            frame.set(JAVA_DOUBLE, 16, width);
            frame.set(JAVA_DOUBLE, 24, height);
            originX = x;
            originY = screenHeight - y - height;

            MemorySegment allocated = (MemorySegment) send.invokeExact(objcClass("NSWindow"), selector("alloc"));
            window = (MemorySegment) linker.downcallHandle(msgSend, SEND_INIT_WINDOW).invokeExact(allocated,
                    selector("initWithContentRect:styleMask:backing:defer:"), frame,
                    borderless ? BORDERLESS : TITLED, BACKING_BUFFERED, false);
            sendBool.invokeExact(window, selector("setReleasedWhenClosed:"), false);
            moveSignature = (MemorySegment) sendForObject.invokeExact(window,
                    selector("methodSignatureForSelector:"), setFrameOrigin);
            // Kept for the life of the window, rather than autoreleased with the pool this runs in
            moveSignature = (MemorySegment) send.invokeExact(moveSignature, selector("retain"));
            sendBool.invokeExact(window, selector("setOpaque:"), true);
            // Tiles touch, so each shadow falls on the neighbouring tiles, and is blended again whenever they change
            sendBool.invokeExact(window, selector("setHasShadow:"), style.shadow());
            if (style.outline()) {
                // A border on the content view's Core Animation layer: drawn round the edge, over the window's
                // background, and composited without redrawing when the colour changes
                MemorySegment view = (MemorySegment) send.invokeExact(window, selector("contentView"));
                sendBool.invokeExact(view, selector("setWantsLayer:"), true);
                MemorySegment layer = (MemorySegment) send.invokeExact(view, selector("layer"));
                MemorySegment black = (MemorySegment) c(coreGraphics, "CGColorCreateSRGB", POINTER_OF_COLOUR)
                        .invokeExact(0.0, 0.0, 0.0, OUTLINE_OPACITY);
                sendObject.invokeExact(layer, selector("setBorderColor:"), black);
                linker.downcallHandle(msgSend, SEND_DOUBLE).invokeExact(layer, selector("setBorderWidth:"),
                        OUTLINE_WIDTH);
            }
            sendLong.invokeExact(window, selector("setLevel:"), FLOATING);
            MemorySegment nsTitle = (MemorySegment) linker.downcallHandle(msgSend, SEND_STRING).invokeExact(
                    objcClass("NSString"), selector("stringWithUTF8String:"), arena.allocateFrom(title));
            sendObject.invokeExact(window, selector("setTitle:"), nsTitle);
            sendObject.invokeExact(window, setBackgroundColor, colour(colour));
            // Show it without making the mole the active app, draw it, and send it to the window server now
            sendVoid.invokeExact(window, selector("orderFrontRegardless"));
            sendVoid.invokeExact(window, display);
            sendVoid.invokeExact(objcClass("CATransaction"), selector("flush"));
            poolPop.invokeExact(pool);
        } catch (Throwable e) {
            throw failed(e);
        }
    }

    @Override
    public void setColour(int rgb) {
        try {
            MemorySegment pool = (MemorySegment) poolPush.invokeExact();
            // NSColor can be made on any thread; the window takes it on the first thread, then redraws
            sendOnMainThread.invokeExact(window, performOnMainThread, setBackgroundColor, colour(rgb), false);
            sendOnMainThread.invokeExact(window, performOnMainThread, display, MemorySegment.NULL, false);
            poolPop.invokeExact(pool);
        } catch (Throwable e) {
            throw failed(e);
        }
    }

    @Override
    public void offset(int dx, int dy) {
        try (Arena call = Arena.ofConfined()) {
            MemorySegment pool = (MemorySegment) poolPush.invokeExact();
            // [window setFrameOrigin:point], packed up to run on the first thread; AppKit measures y upwards
            MemorySegment point = call.allocate(POINT);
            point.set(JAVA_DOUBLE, 0, originX + dx);
            point.set(JAVA_DOUBLE, 8, originY - dy);
            MemorySegment invocation = (MemorySegment) sendForObject.invokeExact(nsInvocation,
                    invocationWithSignature, moveSignature);
            sendObject.invokeExact(invocation, setTarget, window);
            sendObject.invokeExact(invocation, setSelector, setFrameOrigin);
            // Arguments 0 and 1 are the receiver and the selector; the invocation copies the point
            sendArgument.invokeExact(invocation, setArgument, point, 2L);
            sendVoid.invokeExact(invocation, retainArguments);
            sendOnMainThread.invokeExact(invocation, performOnMainThread, invoke, MemorySegment.NULL, false);
            poolPop.invokeExact(pool);
        } catch (Throwable e) {
            throw failed(e);
        }
    }

    @Override
    public void close() {
        try {
            MemorySegment pool = (MemorySegment) poolPush.invokeExact();
            // Ends the process from the first thread, as quitting the app would
            sendOnMainThread.invokeExact(application, performOnMainThread, terminate, MemorySegment.NULL, false);
            poolPop.invokeExact(pool);
        } catch (Throwable e) {
            throw failed(e);
        }
    }

    @Override
    public void run() {
        try {
            sendVoid.invokeExact(application, selector("run"));
        } catch (Throwable e) {
            throw failed(e);
        }
    }

    /** An autoreleased NSColor. */
    private MemorySegment colour(int rgb) throws Throwable {
        return (MemorySegment) sendColour.invokeExact(nsColor, colorWithSrgb, (rgb >> 16 & 0xff) / 255.0,
                (rgb >> 8 & 0xff) / 255.0, (rgb & 0xff) / 255.0, 1.0);
    }

    private MemorySegment objcClass(String name) throws Throwable {
        MemorySegment found = (MemorySegment) getClass.invokeExact(arena.allocateFrom(name));
        if (found.equals(MemorySegment.NULL)) {
            throw new IllegalStateException("No Objective-C class " + name);
        }
        return found;
    }

    private MemorySegment selector(String name) throws Throwable {
        return (MemorySegment) registerSelector.invokeExact(arena.allocateFrom(name));
    }

    /** For a failed foreign call: rethrows unchecked ones, and wraps the rest. */
    private static RuntimeException failed(Throwable e) {
        if (e instanceof Error error) {
            throw error;
        }
        return e instanceof RuntimeException runtime ? runtime : new IllegalStateException(e);
    }
}
