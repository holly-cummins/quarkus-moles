package org.acme.controller;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A webcam, read by an {@code ffmpeg} child process. ffmpeg opens the camera, mirrors the picture (unless told not
 * to), scales and crops it to cover exactly the area the moles tile, and writes raw frames, one after another, with no
 * header: three bytes (blue, green, red) per pixel, row by row. That is the pixel layout of AWT's
 * {@code TYPE_3BYTE_BGR} images, so a mole can use the bytes as they come.
 */
public class Camera {

    /** The camera's settings, from the {@code moles.camera.*} configuration. */
    public record Settings(String format, String device, String inputOptions, int fps, boolean mirror) {

        /**
         * The settings for this machine, with any the user has configured taking priority.
         *
         * @param fps the frame rate, already worked out from the configuration and the toolkit
         */
        static Settings resolve(GameConfig.CameraConfig config, String deviceOverride, int fps) {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String defaultFormat = os.contains("mac") ? "avfoundation" : os.contains("win") ? "dshow" : "v4l2";
            String defaultDevice = os.contains("mac") ? "0" : os.contains("win") ? null : "/dev/video0";
            String format = config.format().orElse(defaultFormat);
            String device = deviceOverride != null ? deviceOverride : config.device().orElse(defaultDevice);
            if (device == null) {
                throw new IllegalArgumentException(
                        "Say which camera to use with --camera, or moles.camera.device (for dshow, such as video=\"Integrated Camera\")");
            }
            return new Settings(format, device, config.inputOptions().orElse(""), fps, config.mirror());
        }
    }

    private final Settings settings;
    private final int width;
    private final int height;
    /** The size of the picture the output is a shrunk copy of, or 0 if the output is the picture itself. */
    private int coverWidth;
    private int coverHeight;
    private volatile Process ffmpeg;
    private volatile boolean stopped;

    /** @param width,height the size of the frames to produce, in pixels */
    public Camera(Settings settings, int width, int height) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("The video needs a size");
        }
        this.settings = settings;
        this.width = width;
        this.height = height;
    }

    /**
     * A camera whose frames are a shrunk copy of a picture {@code coverWidth} x {@code coverHeight} in size, each pixel
     * the average of the part of the picture it stands for. The picture is cropped to the shape of the area, not
     * squashed.
     *
     * @param width,height the size of the frames to produce, in pixels: one for each thing that shows a colour
     */
    public static Camera shrunk(Settings settings, int width, int height, int coverWidth, int coverHeight) {
        Camera camera = new Camera(settings, width, height);
        camera.coverWidth = coverWidth;
        camera.coverHeight = coverHeight;
        return camera;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** The bytes in one frame. */
    public int frameBytes() {
        return Math.multiplyExact(Math.multiplyExact(width, height), 3);
    }

    /** How to install ffmpeg on this OS. */
    static String installHint() {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (os.contains("mac")) {
            return "Install it with 'brew install ffmpeg', and make sure it is on the PATH.";
        }
        if (os.contains("win")) {
            return "Install it with 'winget install ffmpeg' (or 'choco install ffmpeg'), then open a new terminal "
                    + "so it is on the PATH.";
        }
        return "Install it with your package manager, such as 'sudo apt install ffmpeg' (Debian, Ubuntu), "
                + "'sudo dnf install ffmpeg-free' (Fedora) or 'sudo pacman -S ffmpeg' (Arch), and make sure it is "
                + "on the PATH.";
    }

    /** The ffmpeg command line. */
    public List<String> command() {
        return command(List.of());
    }

    /** The ffmpeg command line, with some extra input options (before {@code -i}) found by trial and error. */
    List<String> command(List<String> extraInputOptions) {
        List<String> command = new ArrayList<>(List.of("ffmpeg", "-nostdin", "-loglevel", "error"));
        command.add("-f");
        command.add(settings.format());
        if (!settings.inputOptions().isBlank()) {
            command.addAll(List.of(settings.inputOptions().trim().split("\\s+")));
        }
        command.addAll(extraInputOptions);
        command.add("-i");
        command.add(settings.device());
        // Scale up until the picture covers the whole area, then crop what hangs over the edges
        String filters = (settings.mirror() ? "hflip," : "") + "fps=" + settings.fps() + (coverWidth > 0
                // Crop to the shape of the area, then let the scaler average each patch into a pixel
                ? ",crop='min(iw,ih*" + coverWidth + "/" + coverHeight + ")':'min(ih,iw*" + coverHeight + "/"
                        + coverWidth + ")',scale=" + width + ":" + height + ":flags=area"
                : ",scale=" + width + ":" + height + ":force_original_aspect_ratio=increase,crop=" + width + ":"
                        + height);
        command.addAll(List.of("-an", "-vf", filters, "-f", "rawvideo", "-pix_fmt", "bgr24", "-"));
        return command;
    }

    private static final Pattern MODE = Pattern.compile("(\\d+)x(\\d+)@\\[([\\d.]+)\\s+([\\d.]+)\\]fps");
    private static final Pattern LOG_PREFIX = Pattern.compile("^\\s*(\\[[^\\]]*\\]\\s*)?");
    private static final List<String> PREFERRED_PIXEL_FORMATS = List.of("uyvy422", "yuyv422", "nv12", "yuv420p", "mjpeg");
    /** The most times we'll change the camera's input options and try again. */
    private static final int MAX_ATTEMPTS = 3;

    /*
     * Cameras differ wildly (a Mac camera that only does 30.00003 fps rather than 29.97, or one with no default pixel
     * format), so rather than guess, when ffmpeg can't open the camera we read the list of what the camera supports
     * that ffmpeg prints, and try again with something from it.
     */

    /** The mode to use, from the camera's list of the ones it supports: the smallest that covers the video, or failing that the largest. */
    static String[] chooseMode(List<String> log, int width, int height) {
        double[] best = null;
        for (String line : log) {
            Matcher m = MODE.matcher(line);
            if (!m.find()) {
                continue;
            }
            double w = Double.parseDouble(m.group(1));
            double h = Double.parseDouble(m.group(2));
            double fps = Math.max(Double.parseDouble(m.group(3)), Double.parseDouble(m.group(4)));
            boolean covers = w >= width && h >= height;
            boolean bestCovers = best != null && best[0] >= width && best[1] >= height;
            boolean better = best == null || (covers && !bestCovers) || (covers == bestCovers
                    && (covers ? w * h < best[0] * best[1] : w * h > best[0] * best[1]));
            if (better) {
                best = new double[] { w, h, fps };
            }
        }
        return best == null ? null
                : new String[] { (int) best[0] + "x" + (int) best[1], String.format(Locale.ROOT, "%.6f", best[2]) };
    }

    /** The pixel format to ask for, from the camera's list of the ones it supports. */
    static String choosePixelFormat(List<String> log) {
        List<String> formats = new ArrayList<>();
        boolean listing = false;
        for (String raw : log) {
            String line = LOG_PREFIX.matcher(raw).replaceFirst("").trim();
            if (line.startsWith("Supported pixel formats:")) {
                listing = true;
                line = line.substring("Supported pixel formats:".length()).trim();
            } else if (!line.matches("[a-z0-9_]+")) {
                listing = false;
            }
            if (listing) {
                for (String f : line.split("[\\s,]+")) {
                    if (!f.isEmpty()) {
                        formats.add(f);
                    }
                }
            }
        }
        return PREFERRED_PIXEL_FORMATS.stream().filter(formats::contains).findFirst()
                .orElse(formats.isEmpty() ? null : formats.get(0));
    }

    /** What to add to the input options so that ffmpeg gets on with this camera, given why it failed. May be empty. */
    List<String> fixesFor(List<String> log, List<String> tried) {
        String options = settings.inputOptions() + " " + String.join(" ", tried);
        List<String> fixes = new ArrayList<>();
        boolean badMode = log.stream().anyMatch(l -> l.contains("not supported by the device") && !l.contains("pixel format")
                || l.contains("Supported modes"));
        if (badMode && !options.contains("-framerate") && !options.contains("-video_size")) {
            String[] mode = chooseMode(log, width, height);
            if (mode != null) {
                fixes.addAll(List.of("-framerate", mode[1], "-video_size", mode[0]));
            }
        }
        boolean badFormat = log.stream().anyMatch(l -> l.contains("pixel format") && l.contains("not supported"));
        if (badFormat && !options.contains("-pixel_format")) {
            String format = choosePixelFormat(log);
            if (format != null) {
                fixes.addAll(List.of("-pixel_format", format));
            }
        }
        return fixes;
    }

    /**
     * Starts ffmpeg, and reads frames on a virtual thread, passing each one to {@code onFrame}. A frame is a new array
     * each time, so the receiver can keep it. If ffmpeg can't open the camera with its defaults, but says what the camera
     * can do, ffmpeg is started again using one of those modes.
     *
     * @param onEnd called once, when the video stops, with a message if it stopped for a reason
     */
    public void start(Consumer<byte[]> onFrame, Consumer<String> onEnd) throws IOException {
        Process process = launch(List.of());
        ffmpeg = process;
        // Platform threads: they spend their lives blocked reading pipes, which pins a virtual thread to a carrier
        Thread.ofPlatform().daemon().name("camera-frames").start(() -> {
            List<String> inputExtra = List.of();
            Process current = process;
            String reason = null;
            for (int attempt = 1;; attempt++) {
                List<String> log = Collections.synchronizedList(new ArrayList<>());
                Process running = current;
                Thread errors = Thread.ofPlatform().daemon().name("camera-log").start(() -> {
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(
                            running.getErrorStream(), StandardCharsets.UTF_8))) {
                        for (String line; (line = r.readLine()) != null;) {
                            log.add(line);
                        }
                    } catch (IOException e) {
                        // The process is going away
                    }
                });
                boolean any = false;
                try (DataInputStream video = new DataInputStream(current.getInputStream())) {
                    while (true) {
                        byte[] frame = new byte[frameBytes()];
                        try {
                            video.readFully(frame);
                        } catch (EOFException e) {
                            break;
                        }
                        if (!any) {
                            any = true;
                            synchronized (log) {
                                log.forEach(System.err::println);
                                log.clear();
                            }
                        }
                        onFrame.accept(frame);
                    }
                } catch (IOException e) {
                    reason = "Lost the camera: " + e.getMessage();
                }
                try {
                    errors.join(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (any || stopped) {
                    reason = reason != null || stopped ? reason : "The camera stopped";
                    break;
                }
                List<String> snapshot;
                synchronized (log) {
                    snapshot = new ArrayList<>(log);
                }
                List<String> fixes = attempt < MAX_ATTEMPTS ? fixesFor(snapshot, inputExtra) : List.of();
                if (fixes.isEmpty()) {
                    snapshot.forEach(System.err::println);
                    reason = "ffmpeg ended without producing any video; check the camera and its settings "
                            + "(--camera, moles.camera.*)";
                    break;
                }
                inputExtra = concat(inputExtra, fixes);
                System.err.println("The camera didn't accept ffmpeg's defaults; trying again with "
                        + String.join(" ", inputExtra));
                try {
                    current = launch(inputExtra);
                    ffmpeg = current;
                } catch (IOException e) {
                    reason = e.getMessage();
                    break;
                }
            }
            onEnd.accept(reason);
        });
    }

    private Process launch(List<String> extraInputOptions) throws IOException {
        try {
            return new ProcessBuilder(command(extraInputOptions)).start();
        } catch (IOException e) {
            throw new IOException("Could not start ffmpeg, which molecam needs to read the webcam. " + installHint()
                    + " (" + e.getMessage() + ")", e);
        }
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    public void stop() {
        stopped = true;
        if (ffmpeg != null) {
            ffmpeg.destroy();
        }
    }
}
