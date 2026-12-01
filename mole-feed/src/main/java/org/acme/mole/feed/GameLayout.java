package org.acme.mole.feed;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.IntPredicate;

/**
 * What a game mole shows and where, the same for every toolkit: a picture at the top, and under it the times it took
 * to start, as captions above big numbers. Each toolkit draws it.
 */
public final class GameLayout {

    /** The colour of the times and captions, as 0xRRGGBB. */
    public static final int TEXT = 0xFFF4E0;

    public static final String QUARKUS_CAPTION = "Quarkus started in";
    public static final String PAINT_CAPTION = "window painted in";

    /** A caption above a time. */
    public record Line(String caption, String time) {
    }

    private GameLayout() {
    }

    /**
     * The lines to show.
     *
     * @param quarkusMillis how long Quarkus took to start, if known
     * @param paintMillis   how long the window took to paint, from being launched
     */
    public static List<Line> lines(OptionalDouble quarkusMillis, double paintMillis) {
        List<Line> lines = new ArrayList<>();
        quarkusMillis.ifPresent(millis -> lines.add(new Line(QUARKUS_CAPTION, formatMillis(millis))));
        lines.add(new Line(PAINT_CAPTION, formatMillis(paintMillis)));
        return lines;
    }

    public static String formatMillis(double millis) {
        return String.format("%.1f ms", millis);
    }

    /**
     * How long ago the controller launched this mole, in milliseconds.
     *
     * @param spawnedAtMicros when it did, in microseconds since the epoch. Without it (a mole started by hand), the OS's
     *                        record of the process start time is used, which on Linux is only accurate to 10 ms.
     */
    public static double millisSinceLaunch(Optional<Long> spawnedAtMicros) {
        long now = micros(Instant.now());
        long launched = spawnedAtMicros.orElseGet(
                () -> ProcessHandle.current().info().startInstant().map(GameLayout::micros).orElse(now));
        return (now - launched) / 1000.0;
    }

    private static long micros(Instant instant) {
        return ChronoUnit.MICROS.between(Instant.EPOCH, instant);
    }

    /** Where the picture goes in the window, scaled to fit the top without changing its shape. */
    public static Area picture(Area window, int imageWidth, int imageHeight) {
        double maxWidth = window.width() * 8 / 10.0;
        double maxHeight = window.height() * 55 / 100.0;
        double scale = Math.min(maxWidth / Math.max(1, imageWidth), maxHeight / Math.max(1, imageHeight));
        int width = (int) Math.round(imageWidth * scale);
        int height = (int) Math.round(imageHeight * scale);
        return new Area(window.x() + (window.width() - width) / 2, window.y() + window.height() / 20, width, height);
    }

    /** What is left of the window below the picture, for the text. */
    public static Area belowPicture(Area window, Area picture) {
        int used = picture.y() - window.y() + picture.height();
        return new Area(window.x(), window.y() + used, window.width(), window.height() - used);
    }

    /** The widest and tallest the times can be. Each line is a caption above a time, and the times get most of the height. */
    public static Area timeSize(Area text, int lines) {
        return new Area(0, 0, text.width() * 8 / 10, text.height() / lines * 6 / 10);
    }

    /** The widest and tallest the captions can be. */
    public static Area captionSize(Area text, int lines) {
        return new Area(0, 0, text.width() * 8 / 10, text.height() / lines * 3 / 10);
    }

    /** The widest time, which sets the size the times are drawn at. */
    public static String widest(List<Line> lines) {
        return lines.stream().map(Line::time).reduce((a, b) -> a.length() >= b.length() ? a : b).orElse("");
    }

    /** Where the first line starts, so the lines are centred vertically in the text's area. */
    public static int firstLineTop(Area text, int lines, int captionHeight, int timeHeight) {
        return text.y() + (text.height() - lines * (captionHeight + timeHeight)) / 2;
    }

    /**
     * The largest font size, in whole points, that fits, found by binary search; or the smallest tried if none does.
     * Text grows with its point size, so there is one size at which it stops fitting.
     *
     * @param maxSize the largest to try, which is also the tallest the text can be
     * @param fits    whether the text fits at this size
     */
    public static int largestFit(int maxSize, IntPredicate fits) {
        int minSize = 6;
        int low = minSize;
        int high = Math.max(maxSize, minSize);
        while (low < high) {
            int size = (low + high + 1) / 2;
            if (fits.test(size)) {
                low = size;
            } else {
                high = size - 1;
            }
        }
        return low;
    }
}
