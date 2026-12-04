package org.acme.multiplayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Finds and closes the controller's moles. They are its child processes, started with {@code -Dmole.id=N}. */
final class Moles {

    private Moles() {
    }

    /** Whether a process's command line is mole number {@code id}, rather than another mole or the game-over screen. */
    static boolean isMole(List<String> command, int id) {
        return command.contains("-Dmole.id=" + id) && !command.contains("-Dmole.role=GAME_OVER");
    }

    /** Closes mole number {@code id}, if this process started it; returns whether there was one. */
    static boolean close(int id) {
        boolean[] found = { false };
        ProcessHandle.current().children().filter(child -> isMole(command(child), id)).forEach(mole -> {
            found[0] = true;
            mole.destroy();
        });
        return found[0];
    }

    /** The arguments, and the command line split at spaces for platforms that only give the latter. */
    private static List<String> command(ProcessHandle process) {
        List<String> words = new ArrayList<>();
        process.info().arguments().ifPresent(arguments -> words.addAll(Arrays.asList(arguments)));
        process.info().commandLine().ifPresent(line -> words.addAll(Arrays.asList(line.split(" "))));
        return words;
    }
}
