package org.acme.mole.feed;

/** Colours as 0xRRGGBB. */
public final class Colours {

    private Colours() {
    }

    /** Parses a hex colour such as {@code #4695EB}; the {@code #} is optional. */
    public static int parse(String hex) {
        String digits = hex.startsWith("#") ? hex.substring(1) : hex;
        if (!digits.matches("[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("Colours are six hex digits, as in #4695EB, not " + hex);
        }
        return Integer.parseInt(digits, 16);
    }

    /** The colour {@code amount} of the way from one colour to the other, where 0 is {@code from}. */
    public static int blend(int from, int to, double amount) {
        return channel(from >> 16, to >> 16, amount) << 16
                | channel(from >> 8, to >> 8, amount) << 8
                | channel(from, to, amount);
    }

    private static int channel(int from, int to, double amount) {
        from &= 0xff;
        to &= 0xff;
        return (int) Math.round(from + (to - from) * amount);
    }
}
