package org.acme.controller;

import java.util.List;

import io.vertx.core.Vertx;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "measure", mixinStandardHelpOptions = true,
        description = { "Measure how much memory a mole costs this machine, for each toolkit and mode that has been "
                + "built, so that launch can choose how many moles to start. Each measurement starts a few moles "
                + "and plays them molecam's colours, so it needs a display. Run it from the repository root.",
                "By default only builds that haven't been measured since they were built are measured. Launch "
                        + "measures what it needs itself, if it hasn't been; this does it ahead of time." })
public class MeasureCommand implements Runnable {

    @Inject
    Vertx vertx;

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
        boolean any = false;
        for (Toolkit toolkit : toolkits) {
            for (MoleLauncher.Mode mode : modes) {
                if (mode == MoleLauncher.Mode.AUTO || !Footprint.built(toolkit, mode)
                        || !all && Footprint.measured(toolkit, mode).isPresent()) {
                    continue;
                }
                any = true;
                try {
                    Footprint.measureAndReport(vertx, toolkit, mode);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        if (!any) {
            System.out.println("[mole-footprint] Nothing to measure: no builds"
                    + (all ? "" : " without an up-to-date measurement") + " (use --all to measure again).");
        }
    }
}
