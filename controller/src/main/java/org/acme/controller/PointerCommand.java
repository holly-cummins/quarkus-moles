package org.acme.controller;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "pointer", mixinStandardHelpOptions = true,
        description = "Print where the controller finds the mouse pointer, a few times a second, to check the moles "
                + "can follow it: move the mouse and the numbers should change.")
public class PointerCommand implements Runnable {

    @Option(names = "--seconds", defaultValue = "10", description = "How long to watch (default: ${DEFAULT-VALUE})")
    int seconds;

    @Override
    public void run() {
        Pointer pointer = Pointer.forThisOs();
        if (pointer == null) {
            return;
        }
        for (int i = 0; i < seconds * 4; i++) {
            double[] at = pointer.where();
            System.out.println(at == null ? "pointer not found" : String.format("pointer at %.0f, %.0f", at[0], at[1]));
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
