package org.acme.mole.feed;

/** Colours as 0xRRGGBB. */
public final class Colours {

    private static final int BYTE_MASK = 0xff;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final int HEX_RADIX = 16;
    private static final int HEX_DIGITS = 6;

    private Colours() {
    }

    /** Parses a hex colour such as {@code #4695EB}; the {@code #} is optional. */
    public static int parse(String hex) {
        String digits = hex.startsWith("#") ? hex.substring(1) : hex;
        if (!digits.matches("[0-9a-fA-F]{" + HEX_DIGITS + "}")) {
            throw new IllegalArgumentException("Colours are six hex digits, as in #4695EB, not " + hex);
        }
        return Integer.parseInt(digits, HEX_RADIX);
    }

    public static int red(int rgb) {
        return rgb >> RED_SHIFT & BYTE_MASK;
    }

    public static int green(int rgb) {
        return rgb >> GREEN_SHIFT & BYTE_MASK;
    }

    public static int blue(int rgb) {
        return rgb & BYTE_MASK;
    }

    /** Packs three 0-255 channels into 0xRRGGBB. */
    public static int rgb(int red, int green, int blue) {
        return (red & BYTE_MASK) << RED_SHIFT | (green & BYTE_MASK) << GREEN_SHIFT | blue & BYTE_MASK;
    }

    /** The colour {@code amount} of the way from one colour to the other, where 0 is {@code from}. */
    public static int blend(int from, int to, double amount) {
        return rgb(channel(red(from), red(to), amount),
                channel(green(from), green(to), amount),
                channel(blue(from), blue(to), amount));
    }

    private static int channel(int from, int to, double amount) {
        return (int) Math.round(from + (to - from) * amount);
    }
}
