package org.acme.controller;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A webcam, read by an {@code ffmpeg} child process. ffmpeg opens the camera, mirrors the picture (unless told not
 * to), scales and crops it to cover exactly the area the moles tile, and writes raw frames, one after another, with no
 * header: three bytes (blue, green, red) per pixel, row by row. That is the pixel layout of AWT's
 * {@code TYPE_3BYTE_BGR} images, so a mole can use the bytes as they come.
 */
public class Camera {

    /** The camera's settings, from the {@code moles.camera.*} configuration. */
    public record Settings(String format, String device, String inputOptions, int fps, boolean mirror) {

        /** The settings for this machine, with any the user has configured taking priority. */
        static Settings resolve(GameConfig.CameraConfig config, String deviceOverride) {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String defaultFormat = os.contains("mac") ? "avfoundation" : os.contains("win") ? "dshow" : "v4l2";
            String defaultDevice = os.contains("mac") ? "0" : os.contains("win") ? null : "/dev/video0";
            String format = config.format().orElse(defaultFormat);
            String device = deviceOverride != null ? deviceOverride : config.device().orElse(defaultDevice);
            if (device == null) {
                throw new IllegalArgumentException(
                        "Say which camera to use with --camera, or moles.camera.device (for dshow, such as video=\"Integrated Camera\")");
            }
            return new Settings(format, device, config.inputOptions().orElse(""), config.fps(), config.mirror());
        }
    }

    private final Settings settings;
    private final int width;
    private final int height;
    private Process ffmpeg;

    /** @param width,height the size of the frames to produce, in pixels */
    public Camera(Settings settings, int width, int height) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("The video needs a size");
        }
        this.settings = settings;
        this.width = width;
        this.height = height;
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
        List<String> command = new ArrayList<>(List.of("ffmpeg", "-nostdin", "-loglevel", "error"));
        command.add("-f");
        command.add(settings.format());
        if (!settings.inputOptions().isBlank()) {
            command.addAll(List.of(settings.inputOptions().trim().split("\\s+")));
        }
        command.add("-i");
        command.add(settings.device());
        // Scale up until the picture covers the whole area, then crop what hangs over the edges
        String filters = (settings.mirror() ? "hflip," : "") + "fps=" + settings.fps() + ",scale=" + width + ":" + height
                + ":force_original_aspect_ratio=increase,crop=" + width + ":" + height;
        command.addAll(List.of("-an", "-vf", filters, "-f", "rawvideo", "-pix_fmt", "bgr24", "-"));
        return command;
    }

    /**
     * Starts ffmpeg, and reads frames on a virtual thread, passing each one to {@code onFrame}. A frame is a new array
     * each time, so the receiver can keep it.
     *
     * @param onEnd called once, when the video stops, with a message if it stopped for a reason
     */
    public void start(Consumer<byte[]> onFrame, Consumer<String> onEnd) throws IOException {
        try {
            ffmpeg = new ProcessBuilder(command()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        } catch (IOException e) {
            throw new IOException("Could not start ffmpeg, which molecam needs to read the webcam. " + installHint()
                    + " (" + e.getMessage() + ")", e);
        }
        Process process = ffmpeg;
        Thread.ofVirtual().name("camera-frames").start(() -> {
            String reason = null;
            try (DataInputStream video = new DataInputStream(process.getInputStream())) {
                boolean any = false;
                while (true) {
                    byte[] frame = new byte[frameBytes()];
                    try {
                        video.readFully(frame);
                    } catch (EOFException e) {
                        reason = any ? "The camera stopped" : "ffmpeg ended without producing any video; check "
                                + "the camera and its settings (--camera, moles.camera.*)";
                        break;
                    }
                    any = true;
                    onFrame.accept(frame);
                }
            } catch (IOException e) {
                reason = "Lost the camera: " + e.getMessage();
            }
            onEnd.accept(reason);
        });
    }

    public void stop() {
        if (ffmpeg != null) {
            ffmpeg.destroy();
        }
    }
}
