package org.acme.controller;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "measure", mixinStandardHelpOptions = true,
        description = { "Measure how much memory a mole costs this machine, for each toolkit and mode that has been "
                + "built, so that launch can choose how many moles to start. Each measurement starts a few moles, "
                + "so it needs a display. Run it from the repository root.",
                "By default only builds that haven't been measured since they were built are measured." })
public class MeasureCommand implements Runnable {

    @Option(names = "--toolkit", split = ",",
            description = "Which toolkits to measure: ${COMPLETION-CANDIDATES} (default: all that are built)")
    List<Toolkit> toolkits;

    @Option(names = "--mode", split = ",",
            description = "Which modes to measure: NATIVE, JVM, LEYDEN (default: all that are built)")
    List<MoleLauncher.Mode> modes;

    @Option(names = "--all", description = "Measure again even builds that have a measurement")
    boolean all;

    @Override
    public void run() {
        String why = Footprint.whyNot();
        if (why != null) {
            // Never an error, so a build that runs this doesn't fail on a machine without a display
            System.out.println("[mole-footprint] Not measuring moles: " + why + ". Launch will use its estimates.");
            return;
        }
        List<Toolkit> toolkits = this.toolkits != null ? this.toolkits : List.of(Toolkit.values());
        List<MoleLauncher.Mode> modes = this.modes != null ? this.modes
                : List.of(MoleLauncher.Mode.NATIVE, MoleLauncher.Mode.JVM, MoleLauncher.Mode.LEYDEN);
        List<String> measured = new ArrayList<>();
        for (Toolkit toolkit : toolkits) {
            for (MoleLauncher.Mode mode : modes) {
                if (mode == MoleLauncher.Mode.AUTO || !Footprint.built(toolkit, mode)
                        || !all && Footprint.measured(toolkit, mode).isPresent()) {
                    continue;
                }
                String what = mode + " " + toolkit;
                System.out.printf("[mole-footprint] Measuring %s moles: %d rounds of %d...%n", what,
                        Footprint.ROUNDS, Footprint.MOLES);
                try {
                    OptionalLong bytes = Footprint.measure(toolkit, mode);
                    if (bytes.isPresent()) {
                        System.out.printf("[mole-footprint] A %s mole costs this machine about %.0f MB; written to "
                                + "%s%n", what, bytes.getAsLong() / 1048576.0, Footprint.file(toolkit, mode));
                        measured.add(what);
                    } else {
                        System.out.println("[mole-footprint] Other memory use drowned out the " + what
                                + " measurement; try again with less running.");
                    }
                } catch (java.io.IOException e) {
                    System.out.println("[mole-footprint] Couldn't measure " + what + " moles: " + e.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        if (measured.isEmpty()) {
            System.out.println("[mole-footprint] Nothing measured: no builds"
                    + (all ? "" : " without an up-to-date measurement") + " (use --all to measure again).");
        }
    }
}
