package org.acme.controller;

import java.nio.file.Path;

/**
 * What a mole draws its window with. AWT is the full mole, for every game. The others are cut-down moles for
 * comparing how heavy each way of making a window is: they only show molecam's colours, and are built by their own
 * modules ({@code ./mvnw package -pl mole-swt -am}, and likewise for mole-ffm, with {@code -Dnative} for native ones).
 */
public enum Toolkit {

    /** Java's own AWT, through quarkus-desktop-awt: on macOS every mole has its own Metal pipeline. */
    AWT("mole"),

    /** SWT, through quarkus-desktop-swt: the platform's own widgets, with AppKit or GTK drawing the window. */
    SWT("mole-swt"),

    /**
     * No toolkit: the mole calls AppKit (macOS) or Xlib (Linux) itself, through Java's Foreign Function and Memory
     * API, and only sets its window's background colour.
     */
    FFM("mole-ffm");

    private final String module;

    Toolkit(String module) {
        this.module = module;
    }

    Path nativeExecutable() {
        return Path.of(module, "target", module + "-1.0.0-SNAPSHOT-runner");
    }

    Path jar() {
        return Path.of(module, "target", "quarkus-app", "quarkus-run.jar");
    }

    String module() {
        return module;
    }

    /** Whether the mole can only show molecam's colours. */
    boolean onlyColours() {
        return this != AWT;
    }

    /**
     * Whether the mole has to run on the process's first thread on macOS, which a JVM only gives {@code main} with
     * {@code -XstartOnFirstThread}. AWT starts its own AppKit thread instead.
     */
    boolean needsFirstThreadOnMac() {
        return this != AWT;
    }
}
