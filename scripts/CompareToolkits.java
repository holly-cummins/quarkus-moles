import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Compares how heavy molecam's moles are with each toolkit (AWT, SWT, FFM): runs the controller with each in turn,
 * on a test video, and measures what the moles cost the machine.
 * <p>
 * Run it from the repository root, after building the controller and the moles to compare, for example:
 *
 * <pre>
 * ./mvnw package -Dnative -DskipTests
 * java scripts/CompareToolkits.java
 * </pre>
 *
 * Options: {@code --count N} moles (default 64; more than 100 needs {@code --force}), {@code --mode native|jvm}
 * (default native), {@code --toolkits awt,swt,ffm}, {@code --seconds S} of video to measure (default 20),
 * {@code --rounds R} (default 1), {@code --screen-width W --screen-height H} (default 1920x1080).
 * <p>
 * A toolkit can carry variants after {@code +} signs, to compare ways of making tiles look like separate windows:
 * <ul>
 * <li>{@code +shadow}: FFM moles get window shadows (macOS), which borderless FFM moles otherwise don't have and AWT
 * moles always do.
 * <li>{@code +outline}: FFM moles get a thin dark line just inside their edge.
 * <li>{@code +gapN}: N pixels between tiles, for any toolkit, such as {@code ffm+gap1}.
 * <li>{@code +fpsN}: the camera, and the colours sent to the moles, at N frames a second, for any toolkit, such as
 * {@code ffm+fps30}. Without it, the controller's default for the toolkit: 15 and 10 for AWT, 30 for the others.
 * <li>{@code +wobble}: every mole's window moves, in a wave across the screen, on every frame, for any toolkit: what
 * moving windows costs, as moles running away from the mouse pointer would.
 * </ul>
 * For example {@code --toolkits ffm,ffm+shadow,ffm+gap1,ffm+shadow+gap1,ffm+outline}, or
 * {@code --toolkits ffm+fps10,ffm+fps15,ffm+fps30}. The test picture runs at 30 frames a second, so more than that
 * sends nothing new.
 * <p>
 * Each run starts the controller with the molecam profile and ffmpeg's test picture instead of the webcam, waits until
 * every mole is up, then samples once a second while the video plays: the system's available memory, the window
 * server's memory and CPU, the moles' own memory and CPU, and, on macOS, GPU memory and utilisation (from
 * {@code ioreg}) and {@code footprint} for a few moles. It stops a run early if the machine gets short of memory. The
 * results go to the terminal and to {@code target/toolkit-comparison-*.md}.
 */
public class CompareToolkits {

    private static final Path CONTROLLER = Path.of("controller/target/quarkus-app/quarkus-run.jar");
    private static final Pattern UP = Pattern.compile("(\\d+) .*moles up in ([\\d.]+) ms");
    /** The controller says how often the moles get new colours. */
    private static final Pattern FPS = Pattern.compile("colours to the moles at up to (\\d+) fps");
    /** Stop a run if the system has less than this share of its memory available. */
    private static final double MIN_AVAILABLE_SHARE = 0.15;
    private static final int SAFE_COUNT = 100;
    private static final long UP_TIMEOUT_SECONDS = 90;
    private static final long SETTLE_MILLIS = 3000;
    private static final boolean MAC = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("mac");

    public static void main(String[] args) throws Exception {
        Map<String, String> options = options(args);
        int count = Integer.parseInt(options.getOrDefault("count", "64"));
        String mode = options.getOrDefault("mode", "native").toLowerCase(Locale.ROOT);
        List<String> toolkits = List.of(options.getOrDefault("toolkits", "awt,swt,ffm").toLowerCase(Locale.ROOT)
                .split(","));
        int seconds = Integer.parseInt(options.getOrDefault("seconds", "20"));
        int rounds = Integer.parseInt(options.getOrDefault("rounds", "1"));
        String screenWidth = options.getOrDefault("screen-width", "1920");
        String screenHeight = options.getOrDefault("screen-height", "1080");
        for (String toolkit : toolkits) {
            String[] parts = toolkit.split("\\+");
            if (!List.of("awt", "swt", "ffm").contains(parts[0])) {
                throw new IllegalArgumentException("Unknown toolkit " + parts[0] + "; use awt, swt or ffm");
            }
            for (String variant : List.of(parts).subList(1, parts.length)) {
                if (!variant.equals("shadow") && !variant.equals("outline") && !variant.equals("wobble")
                        && !variant.matches("(gap|fps)\\d+")) {
                    throw new IllegalArgumentException("Unknown variant +" + variant
                            + "; use +shadow, +outline, +wobble, +gapN or +fpsN, such as +gap1 or +fps30");
                }
                if (!parts[0].equals("ffm") && !variant.equals("wobble") && !variant.matches("(gap|fps)\\d+")) {
                    throw new IllegalArgumentException("+" + variant + " is only for FFM moles");
                }
            }
        }
        if (count > SAFE_COUNT && !options.containsKey("force")) {
            System.err.println("More than " + SAFE_COUNT + " moles has crashed a Mac; add --force to try anyway.");
            System.exit(2);
        }
        if (!Files.exists(CONTROLLER)) {
            System.err.println("No controller at " + CONTROLLER + "; build it with ./mvnw package -pl controller -am "
                    + "-DskipTests, and run this from the repository root.");
            System.exit(2);
        }
        long total = totalMemory();
        System.out.printf("Comparing %s, %d %s moles each, %d s of video, %d round(s), on %s %s with %.0f GB%n",
                toolkits, count, mode, seconds, rounds, System.getProperty("os.name"), System.getProperty("os.arch"),
                total / 1e9);

        List<Result> results = new ArrayList<>();
        for (int round = 1; round <= rounds; round++) {
            for (String toolkit : toolkits) {
                String missing = missingBuild(toolkit.split("\\+")[0], mode);
                if (missing != null) {
                    System.out.println("Skipping " + toolkit + ": " + missing);
                    continue;
                }
                System.out.printf("%n== %s, round %d%n", toolkit.toUpperCase(Locale.ROOT), round);
                Result result = run(toolkit, mode, count, seconds, screenWidth, screenHeight, total);
                results.add(result);
                System.out.println(result.summary());
            }
        }
        String report = report(results, count, mode, seconds, total);
        System.out.println();
        System.out.println(report);
        Path out = Path.of("target", "toolkit-comparison-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report);
        System.out.println("Written to " + out);
    }

    private static Map<String, String> options(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--")) {
                throw new IllegalArgumentException("Unexpected argument " + args[i]);
            }
            String name = args[i].substring(2);
            if (name.equals("force")) {
                options.put(name, "true");
            } else if (i + 1 < args.length) {
                options.put(name, args[++i]);
            } else {
                throw new IllegalArgumentException("--" + name + " needs a value");
            }
        }
        return options;
    }

    private static String missingBuild(String toolkit, String mode) {
        String module = toolkit.equals("awt") ? "mole" : "mole-" + toolkit;
        Path needed = mode.equals("native") ? Path.of(module, "target", module + "-1.0.0-SNAPSHOT-runner")
                : Path.of(module, "target", "quarkus-app", "quarkus-run.jar");
        if (Files.exists(needed)) {
            return null;
        }
        return "no " + needed + "; build it with ./mvnw package -pl " + module + " -am -DskipTests"
                + (mode.equals("native") ? " -Dnative" : "");
    }

    // ---------------------------------------------------------------------------------------------------- one run

    record Sample(long available, long serverRss, long gpuMemory, int gpuUtilisation, long molesRss, int moles) {
    }

    /** @param fps how many times a second, at most, the moles got new colours, as the controller said */
    record Result(String toolkit, String fps, int moles, double upMillis, String stopped, Sample before,
            List<Sample> samples, double serverCpu, double molesCpu, OptionalLong footprint, String server) {

        long availableDropPerMole() {
            return moles == 0 ? 0 : (before.available - median(samples, Sample::available)) / moles;
        }

        long peakDropPerMole() {
            long lowest = samples.stream().mapToLong(Sample::available).min().orElse(before.available);
            return moles == 0 ? 0 : (before.available - lowest) / moles;
        }

        long serverGrowth() {
            return median(samples, Sample::serverRss) - before.serverRss;
        }

        long gpuGrowth() {
            return median(samples, Sample::gpuMemory) - before.gpuMemory;
        }

        double gpuUtilisation() {
            return samples.stream().mapToInt(Sample::gpuUtilisation).filter(u -> u >= 0).average().orElse(-1);
        }

        long moleRss() {
            return moles == 0 ? 0 : median(samples, Sample::molesRss) / moles;
        }

        String summary() {
            return String.format(
                    "%s at %s fps: %d moles up in %s; available memory down %s per mole (peak %s); mole RSS %s each; "
                            + "%s %s, CPU %.0f%%; moles' CPU %.0f%% in all; GPU memory %s, busy %s%s",
                    toolkit, fps, moles, upMillis < 0 ? "(never)" : String.format("%.0f ms", upMillis),
                    mb(availableDropPerMole()), mb(peakDropPerMole()), mb(moleRss()), server, growth(serverGrowth()),
                    serverCpu, molesCpu, before.gpuMemory < 0 ? "n/a" : growth(gpuGrowth()),
                    gpuUtilisation() < 0 ? "n/a" : String.format("%.0f%%", gpuUtilisation()),
                    stopped == null ? "" : "; STOPPED EARLY: " + stopped);
        }
    }

    private static Result run(String toolkit, String mode, int count, int seconds, String screenWidth,
            String screenHeight, long total) throws Exception {
        Thread.sleep(SETTLE_MILLIS);
        Sample before = sample(List.of());
        List<String> variants = List.of(toolkit.split("\\+"));
        List<String> command = new ArrayList<>(List.of(javaExecutable(), "-Dquarkus.profile=molecam", "-jar",
                CONTROLLER.toString(), "launch", "--mode", mode, "--toolkit", variants.getFirst(), "-n",
                Integer.toString(count), "--screen-width", screenWidth, "--screen-height", screenHeight));
        for (String option : List.of("gap", "fps")) {
            variants.stream().filter(v -> v.matches(option + "\\d+")).forEach(v -> {
                command.add("--" + option);
                command.add(v.substring(option.length()));
            });
        }
        if (variants.contains("wobble")) {
            command.add("--wobble");
        }
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        // ffmpeg's moving test picture stands in for the webcam, at a webcam's 30 frames a second; the controller
        // takes the frames it wants from that
        builder.environment().put("MOLES_CAMERA_FORMAT", "lavfi");
        builder.environment().put("MOLES_CAMERA_DEVICE", "testsrc2=size=640x480:rate=30");
        builder.environment().put("MOLES_CAMERA_INPUT_OPTIONS", "-re");
        // The moles inherit the controller's environment, and read MOLE_* variables as their mole.* settings
        for (String setting : List.of("shadow", "outline")) {
            String variable = "MOLE_" + setting.toUpperCase(Locale.ROOT);
            if (variants.contains(setting)) {
                builder.environment().put(variable, "true");
            } else {
                builder.environment().remove(variable);
            }
        }
        Process controller = builder.start();
        CompletableFuture<double[]> up = new CompletableFuture<>();
        AtomicReference<String> fps = new AtomicReference<>("?");
        Thread.ofPlatform().daemon().start(() -> {
            try (BufferedReader output = controller.inputReader()) {
                for (String line = output.readLine(); line != null; line = output.readLine()) {
                    // "Mole N exited with code X", "Mole N didn't say it was ready", "Could not launch mole N"
                    if (line.startsWith("MOLECAM") || line.startsWith("Camera at") || line.startsWith("Mole ")
                            || line.startsWith("Could not") || line.contains("Exception") || line.contains("rror")) {
                        System.out.println("  | " + line);
                    }
                    Matcher rate = FPS.matcher(line);
                    if (rate.find()) {
                        fps.set(rate.group(1));
                    }
                    Matcher m = UP.matcher(line);
                    if (m.find()) {
                        up.complete(new double[] { Integer.parseInt(m.group(1)), Double.parseDouble(m.group(2)) });
                    }
                }
            } catch (IOException e) {
                // The controller has gone
            }
            up.complete(new double[] { 0, -1 });
        });

        String stopped = null;
        List<Sample> samples = new ArrayList<>();
        double serverCpu = 0;
        double molesCpu = 0;
        OptionalLong footprint = OptionalLong.empty();
        double[] upResult;
        try {
            upResult = waitForUp(up, controller, total);
            if (upResult == null) {
                stopped = "memory ran short while the moles started";
                upResult = new double[] { moles(controller).size(), -1 };
            } else if (upResult[1] < 0) {
                stopped = controller.isAlive() ? "the moles weren't all up within " + UP_TIMEOUT_SECONDS + " s"
                        : "the controller exited";
            }
            if (stopped == null) {
                List<ProcessHandle> moles = moles(controller);
                String server = windowServer().map(ProcessHandle::pid).map(Object::toString).orElse(null);
                double serverCpuBefore = server == null ? 0 : cpuSeconds(List.of(server));
                List<String> molePids = moles.stream().map(p -> Long.toString(p.pid())).toList();
                double molesCpuBefore = cpuSeconds(molePids);
                long start = System.nanoTime();
                for (int i = 0; i < seconds; i++) {
                    Thread.sleep(1000);
                    Sample sample = sample(moles);
                    samples.add(sample);
                    if (sample.available < total * MIN_AVAILABLE_SHARE) {
                        stopped = String.format("only %.0f%% of memory left", 100.0 * sample.available / total);
                        break;
                    }
                }
                double elapsed = (System.nanoTime() - start) / 1e9;
                serverCpu = server == null ? 0 : 100 * (cpuSeconds(List.of(server)) - serverCpuBefore) / elapsed;
                molesCpu = 100 * (cpuSeconds(molePids) - molesCpuBefore) / elapsed;
                footprint = footprint(moles);
            }
        } finally {
            stop(controller);
        }
        if (samples.isEmpty()) {
            samples.add(sample(List.of()));
        }
        return new Result(toolkit, fps.get(), (int) upResult[0], upResult[1], stopped, before, samples, serverCpu, molesCpu,
                footprint, windowServer().map(p -> p.info().command().map(c -> Path.of(c).getFileName().toString())
                        .orElse("window server")).orElse("window server"));
    }

    /** The controller's "moles up" figures, or null if memory ran short first. */
    private static double[] waitForUp(CompletableFuture<double[]> up, Process controller, long total)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(UP_TIMEOUT_SECONDS);
        while (System.nanoTime() < deadline) {
            try {
                return up.get(500, TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                if (availableMemory() < total * MIN_AVAILABLE_SHARE) {
                    return null;
                }
            }
        }
        return new double[] { moles(controller).size(), -1 };
    }

    /** Stops the controller, which closes its moles, and makes sure they have gone. */
    private static void stop(Process controller) throws InterruptedException {
        List<ProcessHandle> children = controller.descendants().toList();
        controller.destroy();
        if (!controller.waitFor(20, TimeUnit.SECONDS)) {
            controller.destroyForcibly();
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (children.stream().anyMatch(ProcessHandle::isAlive) && System.nanoTime() < deadline) {
            Thread.sleep(200);
        }
        long left = children.stream().filter(ProcessHandle::isAlive).peek(ProcessHandle::destroyForcibly).count();
        if (left > 0) {
            System.out.println("  " + left + " moles were still running after the controller stopped; killed them");
        }
    }

    /** The controller's moles: every process under it but ffmpeg. */
    private static List<ProcessHandle> moles(Process controller) {
        return controller.descendants()
                .filter(p -> !p.info().command().map(c -> c.endsWith("ffmpeg")).orElse(false))
                .toList();
    }

    // ---------------------------------------------------------------------------------------------- measurements

    private static Sample sample(List<ProcessHandle> moles) throws IOException, InterruptedException {
        long serverRss = windowServer().map(p -> rssBytes(List.of(Long.toString(p.pid())))).orElse(0L);
        long[] gpu = MAC ? gpu() : new long[] { -1, -1 };
        List<String> pids = moles.stream().filter(ProcessHandle::isAlive).map(p -> Long.toString(p.pid())).toList();
        return new Sample(availableMemory(), serverRss, gpu[0], (int) gpu[1], rssBytes(pids), pids.size());
    }

    /** The process that composites the windows: WindowServer on macOS, the X server or Wayland compositor on Linux. */
    private static java.util.Optional<ProcessHandle> windowServer() {
        List<String> names = MAC ? List.of("WindowServer")
                : List.of("Xorg", "Xvfb", "Xwayland", "gnome-shell", "kwin_wayland", "kwin_x11");
        for (String name : names) {
            java.util.Optional<ProcessHandle> found = ProcessHandle.allProcesses()
                    .filter(p -> p.info().command().map(c -> c.endsWith("/" + name)).orElse(false)).findFirst();
            if (found.isPresent()) {
                return found;
            }
        }
        if (MAC) {
            // Another user's process, whose command the JDK may not see; ask ps
            try {
                String pid = run("pgrep", "-x", "WindowServer").strip().split("\\s+")[0];
                return pid.isEmpty() ? java.util.Optional.empty() : ProcessHandle.of(Long.parseLong(pid));
            } catch (IOException | InterruptedException | NumberFormatException e) {
                return java.util.Optional.empty();
            }
        }
        return java.util.Optional.empty();
    }

    private static long rssBytes(List<String> pids) {
        if (pids.isEmpty()) {
            return 0;
        }
        try {
            return run("ps", "-o", "rss=", "-p", String.join(",", pids)).lines().map(String::strip)
                    .filter(line -> !line.isEmpty()).mapToLong(Long::parseLong).sum() * 1024;
        } catch (IOException | InterruptedException | NumberFormatException e) {
            return 0;
        }
    }

    /**
     * CPU time the processes have used, in seconds: on Linux from /proc, as ps only gives whole seconds there; on macOS
     * from ps's [[dd-]hh:]mm:ss.ss.
     */
    private static double cpuSeconds(List<String> pids) {
        if (pids.isEmpty()) {
            return 0;
        }
        if (!MAC) {
            double seconds = 0;
            for (String pid : pids) {
                try {
                    String stat = Files.readString(Path.of("/proc", pid, "stat"));
                    // After the command, which is in brackets and may contain spaces: utime and stime are the 12th
                    // and 13th fields, in clock ticks, which are 1/100 s on Linux
                    String[] fields = stat.substring(stat.lastIndexOf(')') + 2).split(" ");
                    seconds += (Long.parseLong(fields[11]) + Long.parseLong(fields[12])) / 100.0;
                } catch (IOException | RuntimeException e) {
                    // Gone
                }
            }
            return seconds;
        }
        try {
            double seconds = 0;
            for (String line : run("ps", "-o", "time=", "-p", String.join(",", pids)).lines().map(String::strip)
                    .filter(l -> !l.isEmpty()).toList()) {
                double days = 0;
                if (line.contains("-")) {
                    days = Double.parseDouble(line.substring(0, line.indexOf('-')));
                    line = line.substring(line.indexOf('-') + 1);
                }
                double value = 0;
                for (String part : line.split(":")) {
                    value = value * 60 + Double.parseDouble(part);
                }
                seconds += days * 86400 + value;
            }
            return seconds;
        } catch (IOException | InterruptedException | NumberFormatException e) {
            return 0;
        }
    }

    /** macOS: the GPU's memory in use and how busy it is, from the accelerator's performance statistics. */
    private static long[] gpu() {
        try {
            String stats = run("ioreg", "-r", "-d", "1", "-w", "0", "-c", "IOAccelerator");
            Matcher memory = Pattern.compile("\"In use system memory\"=(\\d+)").matcher(stats);
            Matcher busy = Pattern.compile("\"Device Utilization %\"=(\\d+)").matcher(stats);
            return new long[] { memory.find() ? Long.parseLong(memory.group(1)) : -1,
                    busy.find() ? Long.parseLong(busy.group(1)) : -1 };
        } catch (IOException | InterruptedException e) {
            return new long[] { -1, -1 };
        }
    }

    /**
     * macOS: the median of {@code footprint}'s figure for a few moles, which counts the graphics memory a process
     * owns, unlike its RSS.
     */
    private static OptionalLong footprint(List<ProcessHandle> moles) {
        if (!MAC) {
            return OptionalLong.empty();
        }
        Pattern figure = Pattern.compile("Footprint:\\s*([\\d.]+)\\s*([KMG])B");
        List<Long> values = new ArrayList<>();
        for (ProcessHandle mole : moles.stream().limit(3).toList()) {
            try {
                Matcher m = figure.matcher(run("footprint", "-p", Long.toString(mole.pid())));
                if (m.find()) {
                    double value = Double.parseDouble(m.group(1));
                    values.add((long) (value * switch (m.group(2)) {
                        case "K" -> 1024L;
                        case "M" -> 1024L * 1024;
                        default -> 1024L * 1024 * 1024;
                    }));
                }
            } catch (IOException | InterruptedException e) {
                // No footprint tool
            }
        }
        if (values.isEmpty()) {
            return OptionalLong.empty();
        }
        values.sort(null);
        return OptionalLong.of(values.get(values.size() / 2));
    }

    private static long totalMemory() throws IOException, InterruptedException {
        if (MAC) {
            return Long.parseLong(run("sysctl", "-n", "hw.memsize").strip());
        }
        Matcher m = Pattern.compile("(?m)^MemTotal:\\s+(\\d+) kB").matcher(Files.readString(Path.of("/proc/meminfo")));
        return m.find() ? Long.parseLong(m.group(1)) * 1024 : 0;
    }

    /**
     * The memory the system could hand out without swapping: on Linux the kernel's MemAvailable, on macOS free,
     * inactive and speculative pages. Only changes matter here.
     */
    private static long availableMemory() throws IOException, InterruptedException {
        if (!MAC) {
            Matcher m = Pattern.compile("(?m)^MemAvailable:\\s+(\\d+) kB")
                    .matcher(Files.readString(Path.of("/proc/meminfo")));
            return m.find() ? Long.parseLong(m.group(1)) * 1024 : 0;
        }
        String vmStat = run("vm_stat");
        Matcher size = Pattern.compile("page size of (\\d+) bytes").matcher(vmStat);
        long pageSize = size.find() ? Long.parseLong(size.group(1)) : 16384;
        long pages = 0;
        for (String kind : List.of("free", "inactive", "speculative")) {
            Matcher m = Pattern.compile("(?m)^Pages " + kind + ":\\s+(\\d+)\\.").matcher(vmStat);
            if (m.find()) {
                pages += Long.parseLong(m.group(1));
            }
        }
        return pages * pageSize;
    }

    // ------------------------------------------------------------------------------------------------- reporting

    private static String report(List<Result> results, int count, String mode, int seconds, long total) {
        StringBuilder report = new StringBuilder();
        report.append(String.format("# Molecam toolkit comparison%n%n%d %s moles per run, %d s of video each, on %s %s"
                + " with %.0f GB, %s%n%n", count, mode, seconds, System.getProperty("os.name"),
                System.getProperty("os.arch"), total / 1e9, LocalDateTime.now().format(
                        DateTimeFormatter.ISO_LOCAL_DATE_TIME).substring(0, 16)));
        report.append("| Toolkit | Colour fps | Moles up | Up in | Memory per mole (system) | Peak per mole | Mole RSS | "
                + "Mole footprint | Window server memory | Window server CPU | Moles' CPU | GPU memory | GPU busy | "
                + "Notes |\n");
        report.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (Result r : results) {
            report.append(String.format(
                    "| %s | %s | %d | %s | %s | %s | %s | %s | %s | %.0f%% | %.0f%% | %s | %s | %s |%n",
                    r.toolkit.toUpperCase(Locale.ROOT), r.fps, r.moles,
                    r.upMillis < 0 ? "—" : String.format("%.0f ms", r.upMillis), mb(r.availableDropPerMole()),
                    mb(r.peakDropPerMole()), mb(r.moleRss()),
                    r.footprint.isPresent() ? mb(r.footprint.getAsLong()) : "n/a", growth(r.serverGrowth()),
                    r.serverCpu, r.molesCpu, r.before.gpuMemory < 0 ? "n/a" : growth(r.gpuGrowth()),
                    r.gpuUtilisation() < 0 ? "n/a" : String.format("%.0f%%", r.gpuUtilisation()),
                    r.stopped == null ? "" : "stopped early: " + r.stopped));
        }
        report.append("""

                - **Memory per mole (system)**: how much less memory the system had available while the video \
                played, divided by the moles. It includes what the window server and GPU spend on them, which a \
                mole's own figures leave out. Other programs using memory at the same time skew it.
                - **Mole RSS** is a mole's resident memory, including libraries shared with the other moles; \
                **mole footprint** (macOS) is what macOS charges the process, graphics memory included.
                - **Window server**: WindowServer on macOS, the X server or compositor on Linux: how much its \
                memory grew, and its average CPU while the video played (100% is one core).
                - **GPU** (macOS): the change in the GPU's memory in use, and how busy it was on average.
                """);
        return report.toString();
    }

    private static String mb(long bytes) {
        return String.format("%.1f MB", bytes / 1048576.0);
    }

    private static String growth(long bytes) {
        return (bytes >= 0 ? "+" : "") + mb(bytes);
    }

    private static long median(List<Sample> samples, java.util.function.ToLongFunction<Sample> value) {
        long[] values = samples.stream().mapToLong(value).sorted().toArray();
        return values.length == 0 ? 0 : values[values.length / 2];
    }

    private static String run(String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return output;
    }

    private static String javaExecutable() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }
}
