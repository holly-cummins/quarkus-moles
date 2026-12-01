package org.acme.controller;

import java.util.ArrayList;
import java.util.List;

import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/** The flags that choose which moles to run: how they are run, and what they draw their windows with. */
class MoleChoice {

    @Spec(Spec.Target.MIXEE)
    CommandSpec spec;

    @Option(names = "--native", description = "Run native moles (the default, if they have been built)")
    boolean nativeMode;

    @Option(names = "--jvm", description = "Run moles on the JVM")
    boolean jvm;

    @Option(names = "--leyden", description = "Run moles on the JVM with a Leyden AOT cache (AWT moles only)")
    boolean leyden;

    @Option(names = "--awt", description = "Draw windows with AWT: the heaviest mole, and the only one with a Leyden build")
    boolean awt;

    @Option(names = "--swt", description = "Draw windows with SWT (the default for the games)")
    boolean swt;

    @Option(names = "--ffm", description = "Draw windows with no toolkit, calling AppKit or Xlib directly (molecam only)")
    boolean ffm;

    /**
     * Options typed before the command name, as in {@code moles --jvm launch}, land in {@link MolesCommand}'s unmatched
     * arguments and would otherwise be dropped without a word.
     */
    void checkPlacement() {
        if (spec.parent() != null && spec.parent().userObject() instanceof MolesCommand top
                && !top.launchArguments.isEmpty()) {
            throw new ParameterException(spec.commandLine(), "Put options after the command name, as in `moles "
                    + spec.name() + " " + String.join(" ", top.launchArguments) + "`, not before it");
        }
    }

    /** Every mode asked for, in the order the flags are listed. */
    List<MoleLauncher.Mode> modes() {
        List<MoleLauncher.Mode> modes = new ArrayList<>();
        if (nativeMode) {
            modes.add(MoleLauncher.Mode.NATIVE);
        }
        if (jvm) {
            modes.add(MoleLauncher.Mode.JVM);
        }
        if (leyden) {
            modes.add(MoleLauncher.Mode.LEYDEN);
        }
        return modes;
    }

    /** Every toolkit asked for, in the order the flags are listed. */
    List<Toolkit> toolkits() {
        List<Toolkit> toolkits = new ArrayList<>();
        if (awt) {
            toolkits.add(Toolkit.AWT);
        }
        if (swt) {
            toolkits.add(Toolkit.SWT);
        }
        if (ffm) {
            toolkits.add(Toolkit.FFM);
        }
        return toolkits;
    }

    /** The one mode asked for, or {@code AUTO} if none was; an error if there is more than one. */
    MoleLauncher.Mode mode() {
        checkPlacement();
        List<MoleLauncher.Mode> modes = modes();
        if (modes.size() > 1) {
            throw new ParameterException(spec.commandLine(), "Choose one of --native, --jvm and --leyden");
        }
        return modes.isEmpty() ? MoleLauncher.Mode.AUTO : modes.getFirst();
    }

    /** The one toolkit asked for, or null if none was; an error if there is more than one. */
    Toolkit toolkit() {
        List<Toolkit> toolkits = toolkits();
        if (toolkits.size() > 1) {
            throw new ParameterException(spec.commandLine(), "Choose one of --awt, --swt and --ffm");
        }
        return toolkits.isEmpty() ? null : toolkits.getFirst();
    }
}
