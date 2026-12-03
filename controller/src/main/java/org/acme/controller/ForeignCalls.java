package org.acme.controller;

import java.util.List;
import java.util.stream.Stream;

import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeForeignAccess;

/**
 * Tells the native build which foreign calls the controller makes, to find the mouse pointer ({@link Pointer}) and the
 * screen's size ({@link Screen}), so the
 * native executable has the code for them; the native build names this feature (see the pom).
 */
public final class ForeignCalls implements Feature {

    @Override
    public void duringSetup(DuringSetupAccess access) {
        Stream.of(Pointer.CoreGraphicsPointer.DOWNCALLS, Pointer.X11Pointer.DOWNCALLS, Screen.DOWNCALLS,
                EscapeKey.CoreGraphicsKey.DOWNCALLS, EscapeKey.X11Key.DOWNCALLS)
                .flatMap(List::stream).distinct()
                .forEach(RuntimeForeignAccess::registerForDowncall);
    }
}
