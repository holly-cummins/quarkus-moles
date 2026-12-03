# Quarkus Whack-a-Mole, Mole Apocalypse, and MoleCam

A demo of Quarkus's fast start-up speed and lean footprint: how many Quarkus applications can you launch, and what can you do with them?

## Quick start

1. Set up Java (25 or higher) and GraalVM (CE 25.1 or newer): `mise trust && mise install`
3. Build the application: `./mvnw package -Dnative -DskipTests`. This will launch some windows for calibration, and take around four minutes.

### Play Whack-a-Mole

```shell
java -jar controller/target/quarkus-app/quarkus-run.jar
```

https://github.com/user-attachments/assets/c2d74354-6410-4299-8adf-193a66d887e9

### Play Mole Apocalypse

```
java -Dquarkus.profile=apocalypse -jar controller/target/quarkus-app/quarkus-run.jar
```

https://github.com/user-attachments/assets/0633b24e-49bc-4e44-a4bd-7fad043b988c





Try to destroy the moles before they fill the screen – it's hard. Native moles are the hardest, because they start the fastest. Add `--leyden` or `--jvm` to slow them down and make it easier.

### Try out the MoleCam

Install [ffmpeg](https://ffmpeg.org), for example, with `brew install ffmpeg`.

Then launch:

```
java -Dquarkus.profile=molecam -jar controller/target/quarkus-app/quarkus-run.jar
```

Every pixel is a process – not just any process, but a full Quarkus application. The number of pixels is tuned to the available resources.


https://github.com/user-attachments/assets/7672737d-c6a3-4363-bc6a-2e8a31b1cfef


## Command-line options

`java -jar controller/target/quarkus-app/quarkus-run.jar --help` shows all command-line options. The ones that choose which moles to run are:

| Option | |
|---|---|
| `--native` | Native moles. The default, if they have been built. |
| `--jvm` | Moles on the JVM. |
| `--leyden` | Moles on the JVM with a Leyden AOT cache (AWT only; see [Leyden](#leyden)). |
| `--awt` | Draw windows with AWT. The fallback where there's no SWT mole, and the only toolkit with a Leyden build. |
| `--swt` | Draw windows with SWT. The default for the games. |
| `--ffm` | Draw windows with no toolkit: AppKit or Xlib directly. Molecam only, and its default. |

Choose at most one of the modes and one of the toolkits (`measure` accepts several of each).

Which game to play is a profile, set before the controller starts:

| Profile | |
|---|---|
| (none) | Whack-a-mole |
| `-Dquarkus.profile=apocalypse` | Mole apocalypse |
| `-Dquarkus.profile=molecam` | Molecam |

`QUARKUS_PROFILE=apocalypse` in the environment does the same.

## Under the covers

The repo has two main Quarkus applications:

| Module | What it is |
|---|---|
| `mole-awt` | One AWT window (with the Quarkiverse `quarkus-desktop-awt` extension). Its position and size come from system properties (`-Dmole.x`, `-Dmole.y`, `-Dmole.width`, `-Dmole.height`, `-Dmole.borderless`), so it paints without waiting on the network. |
| `controller` | A picocli CLI (`moles`) that works out the tile layout and spawns one mole process per tile. |

There are also two cut-down moles for comparing how heavy each way of making a window is (see [Comparing toolkits](#comparing-toolkits)). They only show molecam's colours:

| Module | What it is |
|---|---|
| `mole-swt` | An SWT window (with `quarkus-desktop-swt`). |
| `mole-ffm` | No toolkit: it calls AppKit on macOS, or Xlib on Linux, itself, with Java's Foreign Function and Memory API, and only sets its window's background colour. |
| `mole-feed` | What those two share: reading the colours from the controller. |


If a native mole has been built it is used automatically; add `--jvm` (or `--leyden`) to compare. Press Ctrl-C in the terminal to stop the controller, which closes every mole; if the moles cover the terminal, see [When the moles cover the screen](#when-the-moles-cover-the-screen). [DEMO.md](DEMO.md) is a script for showing all three modes in a talk.



```mermaid
flowchart LR
    subgraph OS["Operating system"]
        SCREEN["Main screen size"]
        POINTER["Mouse pointer"]
        CAMERA["Webcam (molecam only)"]
    end

    subgraph CONTROLLER["Controller: one process, a picocli CLI"]
        FLEET["Grid, Board, Fleet, Spawner<br/>work out the tiles, launch moles,<br/>replace the ones that close"]
        RIPPLE["Ripple, or PointerRelay<br/>when the moles do the ripple themselves"]
        FEED["VideoFeed<br/>websocket server on 127.0.0.1:8765"]
        FFMPEG["ffmpeg child process<br/>one pixel per mole"]
    end

    subgraph MOLES["Moles: one process per tile, each a Quarkus app with one window"]
        MOLE1["Mole 0"]
        MOLE2["Mole 1"]
        MOLEN["Mole N"]
    end

    SCREEN -->|"grid size"| FLEET
    POINTER -->|"polled 30 times a second"| RIPPLE
    CAMERA --> FFMPEG
    FFMPEG -->|"raw frames"| FEED
    RIPPLE -->|"window offsets, or the pointer's position"| FEED
    FLEET -->|"starts each mole with -Dmole.x, y, width, height"| MOLES
    MOLES -->|"prints mole-ready once its window has painted"| FLEET
    FEED -->|"websocket /video/ID: a colour, and where to put the window"| MOLES
    MOLE1 <-->|"UDP, port 20000 + slot: ripple to the four neighbours"| MOLE2
    MOLE2 <-->|"UDP"| MOLEN
```


#### Comparing toolkits

On macOS every AWT mole sets up its own Metal pipeline, GPU command queues and back buffer, however little it draws, and hundreds of them have crashed a Mac's GPU. So molecam runs moles that draw with something else: `ffm` moles by default, on macOS and Linux, where they have been built; otherwise AWT ones, and it says why. Choose with `--awt`, `--swt` or `--ffm` (or `moles.toolkit`):

- `awt`: the first mole, which the games used to use. It's the fallback where there's no SWT or FFM mole, and the only one with a Leyden build.
- `swt`: an SWT window, and the games' default. In molecam, AppKit (macOS) or GTK (Linux) fills it with its background colour. In the games it shows the same pictures, times and entrance as the AWT mole, and in one run of apocalypse the game ended in 7 s against 10.5 s with AWT.
- `ffm` (molecam's default): no toolkit. The mole makes an `NSWindow` (macOS) or X11 window (Linux) itself, through FFM, and changes its background colour; AppKit or the X server does the drawing. On macOS it never touches Metal itself.

FFM moles show molecam's colours and nothing else: no times, no clicks, no games. Build them with the rest (`./mvnw package -Dnative`), or on their own with `./mvnw package -pl mole-swt,mole-ffm -am -Dnative`. JVM ones on macOS need the process's first thread, and the controller starts them with `-XstartOnFirstThread`.

`scripts/CompareToolkits.java` runs molecam with each toolkit in turn, on ffmpeg's test picture rather than the webcam, and measures what the moles cost: how long they took to come up, how much less memory the system had while the video played (per mole), the moles' own memory and CPU, the window server's memory and CPU, and on macOS the GPU's memory and how busy it was (from `ioreg`), and `footprint` for a few moles. Run it from the repository root, after a build:

```
java scripts/CompareToolkits.java                 # 64 native moles each, 20 s of video
java scripts/CompareToolkits.java --mode jvm --count 32 --toolkits awt,ffm --seconds 30 --rounds 2
```

AWT windows on macOS always have a shadow (a plain AWT `Frame` has no way to turn it off), and borderless FFM moles have none, so they can differ in WindowServer and GPU load for that reason alone. `+fpsN` runs the camera and colours at N frames a second, for any toolkit, so `--toolkits ffm+fps10,ffm+fps30` shows what a faster picture costs. `--toolkits ffm,ffm+shadow` measures what shadows cost: `+shadow` gives the FFM moles shadows, through the `mole.shadow` setting (`MOLE_SHADOW=true` on the controller, which the moles inherit). Shadows make touching tiles look like separate windows; to compare another way, `+gapN` leaves N pixels between tiles (the controller's `--gap`; any toolkit).

`+wobble` (any toolkit; the controller's `--wobble`) moves every mole's window on every frame, in a wave spreading out from the middle of the screen, a quarter of a tile each way: `--toolkits ffm,ffm+wobble` shows what moving windows costs, for moles that run away from the mouse pointer. Only the moles near the pointer would move, so this is the worst case.

It refuses more than 100 moles without `--force`, and stops a run early if less than 15% of memory is available. The results go to the terminal and to `target/toolkit-comparison-*.md`.

Results on an Apple Silicon Mac with 52 GB, 64 native moles and 20 s of video each (ranges where there were several runs):

| | AWT | SWT | FFM | FFM + shadow |
|---|---|---|---|---|
| Window shadow | yes | probably not | no | yes |
| Moles up in | 4.2 s | 4.4 s | 2.3–3.2 s | 2.5–2.6 s |
| Memory per mole (system) | 206 MB | 24 MB | 13–21 MB | 15–17 MB |
| Mole footprint | 230 MB | 18 MB | 15 MB | 15 MB |
| Mole RSS | 120 MB | 98 MB | 83 MB | 83 MB |
| GPU memory | +10.9 GB | +0.1 GB | about 0 | +0.2 GB |
| GPU busy | 76% | 1% | 0% | 43–44% |
| Window server CPU | 46% | 15% | 15–17% | 27–31% |
| Moles' CPU, all 64 | 49% | 14% | 17–18% | 14–15% |

Nearly all of an AWT mole's cost is GPU memory: each one sets up its own Metal pipeline. Shadows cost GPU time and WindowServer CPU, but little memory. GPU memory is system-wide, so other apps move it by a few hundred MB.

## Native, JVM and Leyden

If a native mole has been built, it's used automatically. Use `--jvm`, `--leyden` (see Leyden, above) or `--native` to choose. Add `--dry-run` to print the commands instead of running them, and `--help` to see all options.

### Leyden

Leyden mode runs JVM moles with a JDK AOT cache ([JEP 483](https://openjdk.org/jeps/483) and successors, JDK 25), which Quarkus builds by recording a training run of the app. Build the mole with the `leyden` profile:

```
./mvnw verify -pl mole-awt -am -Dleyden
```

This packages the mole as an `aot-jar`, then runs `MoleTrainingIT` while the JVM records what the mole does: the `training` profile makes it a target that makes its entrance and then clicks itself, so the recording covers a whole mole's life. Quarkus then writes the cache to `mole/target/quarkus-app/app.aot`. The training run opens a window, so it needs a display (on a headless Linux box, use `xvfb-run`).

Then launch with `--leyden`. The cache only works on the exact JDK that built it, so run the controller with the same `java`. After a Leyden build, `--jvm` runs the same `aot-jar` without the cache, which Quarkus says is a little slower than its usual `fast-jar`; a normal build puts the `fast-jar` back.

Filling the screen in mole apocalypse (25 moles), without clicking, on a 10-core Linux box with a virtual display (Xvfb):

| Mole | Fills the screen in | One mole paints in |
|---|---|---|
| JVM | 5.5–6.7 s | 225–270 ms |
| Leyden | 2.6–2.8 s | 123–132 ms |
| Native | 0.4–0.5 s | about 20 ms |

JVM moles are started to paint as soon as they can. The controller runs them with `-XX:TieredStopAtLevel=1 -XX:+UseSerialGC -XX:-UsePerfData` (a mole is too short-lived for the optimising compiler to pay off), and the Leyden training run uses the same options, so the cache matches.

The moles used to be SWT windows. AWT makes little difference on the JVM, but a native AWT mole paints about three times as fast as a native SWT one, which had to start GTK: with SWT, the screen filled in 5.8 s on the JVM, 3.7 s with Leyden and 1.4 s native.

## Stopping the moles

Stopping the controller (Ctrl-C) closes every mole it started. A mole that exits with an error within a second of launch, or before it has painted its window, isn't replaced, so a broken build doesn't relaunch forever.

### When the moles cover the screen

Moles float above every other window, so with enough of them, or on a small screen, they hide the terminal you started them from, and Activity Monitor too. You don't need to see the terminal to stop them:

0. **Press Escape.** The controller asks the operating system whether Escape is down, so it works whichever window has the keyboard focus, and stops the controller and closes every mole. (It stops them from any app, so don't press Escape elsewhere while the moles are running.) On macOS it only works if the system lets the controller read the keyboard state; if Escape does nothing, use Ctrl-C.
1. **Press Ctrl-C.** The moles never take keyboard focus, so unless you've clicked on one, the controller's terminal still has it, and Ctrl-C stops the controller and closes the moles.
2. **If you've clicked on a mole,** press Cmd-Tab (Alt-Tab elsewhere) to switch back to your terminal, then Ctrl-C. Native moles aren't in the Cmd-Tab list, so the terminal is easy to find; its window stays hidden behind the moles, but it gets your keystrokes.
3. **If that doesn't work,** open a new terminal and stop the controller: on macOS, Cmd-Space opens Spotlight, which shows above the moles, to start Terminal. Type, even if you can't see it, `pkill -f quarkus-run.jar`. The moles close once the controller has gone; if any stay, `pkill -f mole.id=` closes them, as every mole is started with a `-Dmole.id`.
4. **As a last resort,** log out (Cmd-Shift-Q on macOS), or run the same `pkill` commands over `ssh` from another machine.

JVM moles on macOS each get a Dock icon, because the `java` launcher isn't an app bundle; native moles don't. Set `MOLE_MACOS_HIDE_DOCK_ICON=true` before starting the controller to keep JVM moles out of the Dock too.

## Calibration and benchmarking 


The controller's `measure` command measures what a mole costs this machine, for each toolkit (AWT, SWT, FFM) and mode (native, JVM, Leyden) that has been built: it starts 8 moles, plays them molecam's colours for a few seconds, as a camera would, and sees how much less memory the system has while they paint, which counts the window server and GPU memory a mole's own figures leave out (on a Mac that is most of it). Three rounds, keeping the median; a round where a mole never paints is tried again. Each result goes to `<module>/target/mole-footprint-<mode>.properties`, and molecam's default count uses the one for the toolkit and mode being launched, as long as it's newer than the build. If there isn't one, launch measures it first (about 20 seconds), and says so; it only falls back to an estimate when it can't measure. To measure ahead of time, run it from the repository root after building:

```
java -jar controller/target/quarkus-app/quarkus-run.jar measure            # every build not yet measured
java -jar controller/target/quarkus-app/quarkus-run.jar measure --all      # measure everything again
java -jar controller/target/quarkus-app/quarkus-run.jar measure --ffm --native --jvm
```


## Notes

- On macOS, native moles stay out of the Dock and don't steal focus, thanks to an Info.plist embedded at build time (the `macos` profile in `mole-awt/pom.xml`).
- The AWT moles haven't been tried on macOS yet. Native AWT on macOS needs GraalVM 25.1 or newer (pinned in `mise.toml`) and the Xcode Command Line Tools.
- Moles float above other windows, and a click on one registers even when another app is active.
- On Linux, AWT always talks to X11, so under Wayland the moles run through XWayland.
- Native moles need the AWT libraries (`lib*.so` on Linux, `lib*.dylib` on macOS) that the build puts next to the executable. On Linux they also need the system's X11 libraries; the [quarkus-desktop-awt docs](https://docs.quarkiverse.io/quarkus-desktop/dev/awt.html) list them.
