package org.acme.controller;

import java.util.function.BooleanSupplier;

/**
 * Calls an action once when Escape is pressed, wherever the keyboard focus is: the way out when the moles cover the
 * terminal, so Ctrl-C can't be reached.
 */
final class EscapeWatcher {

    /** Often enough to catch even a quick tap. */
    static final long POLL_MILLIS = 20;

    private EscapeWatcher() {
    }

    /**
     * Starts watching, if the operating system can say whether Escape is down, and returns whether it is watching.
     *
     * @param onEscape called once, on the watcher's thread
     */
    static boolean start(Runnable onEscape) {
        EscapeKey key = EscapeKey.forThisOs();
        if (key == null) {
            return false;
        }
        Thread.ofPlatform().daemon().name("mole-escape").start(() -> watch(key::down, onEscape, POLL_MILLIS));
        return true;
    }

    /**
     * Polls until Escape is pressed, then calls the action and returns. Escape that was already down when watching
     * began doesn't count: it has to be let go first, so the key press that started the game can't end it.
     */
    static void watch(BooleanSupplier down, Runnable onEscape, long pollMillis) {
        boolean released = false;
        try {
            while (true) {
                if (down.getAsBoolean()) {
                    if (released) {
                        onEscape.run();
                        return;
                    }
                } else {
                    released = true;
                }
                Thread.sleep(pollMillis);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            System.err.println("Escape won't stop the moles, as asking the keyboard failed: " + e);
        }
    }
}
