package org.acme.mole.ffm;

import java.lang.foreign.FunctionDescriptor;
import java.util.stream.Stream;

import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeForeignAccess;

/**
 * Tells the native build which foreign calls the mole makes, so the native executable has the code for them. Every
 * shape of call ({@link FunctionDescriptor}) has to be registered; the native build of the mole names this feature
 * (see the pom).
 */
public final class ForeignCalls implements Feature {

    @Override
    public void duringSetup(DuringSetupAccess access) {
        Stream.concat(AppKitWindow.DOWNCALLS.stream(), X11Window.DOWNCALLS.stream()).distinct()
                .forEach(RuntimeForeignAccess::registerForDowncall);
    }
}
