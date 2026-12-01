# Quarkus whack-a-mole

A demo of Quarkus start-up speed: a controller launches a fleet of mole windows that tile the screen.

The repo has two main Quarkus applications:

| Module | What it is |
|---|---|
| `mole` | One AWT window (with the Quarkiverse `quarkus-desktop-awt` extension). Its position and size come from system properties (`-Dmole.x`, `-Dmole.y`, `-Dmole.width`, `-Dmole.height`, `-Dmole.borderless`), so it paints without waiting on the network. |
| `controller` | A picocli CLI (`moles`) that works out the tile layout and spawns one mole process per tile. |

There are also two cut-down moles for comparing how heavy each way of making a window is (see [Comparing toolkits](#comparing-toolkits)). They only show molecam's colours:

| Module | What it is |
|---|---|
| `mole-swt` | An SWT window (with `quarkus-desktop-swt`). |
| `mole-ffm` | No toolkit: it calls AppKit on macOS, or Xlib on Linux, itself, with Java's Foreign Function and Memory API, and only sets its window's background colour. |
| `mole-feed` | What those two share: reading the colours from the controller. |

## Quick start

You need JDK 25 (or [mise](https://mise.jdx.dev), which also installs the GraalVM that native builds need: `mise trust && mise install`), and [ffmpeg](https://ffmpeg.org) on the `PATH` for molecam. Build, then run everything from the repository root:

```
./mvnw package                  # JVM build; add -Dnative for native moles, which start far faster
```

The three modes:

```
# 1. Whack-a-mole: a grid of moles; click the one that shows a mole, and the moles run from your pointer
java -jar controller/target/quarkus-app/quarkus-run.jar launch --count 12

# 2. Mole apocalypse: moles keep arriving from the bottom of the screen until it is full
java -Dquarkus.profile=apocalypse -jar controller/target/quarkus-app/quarkus-run.jar launch

# 3. Molecam: every mole is one pixel of your webcam picture
java -Dquarkus.profile=molecam -jar controller/target/quarkus-app/quarkus-run.jar launch
```

If a native mole has been built it is used automatically; add `--mode JVM` (or `LEYDEN`) to compare. Press Ctrl-C in the terminal to stop the controller, which closes every mole; if the moles cover the terminal, see [When the moles cover the screen](#when-the-moles-cover-the-screen). [DEMO.md](DEMO.md) is a script for showing all three modes in a talk.

## Build

```
./mvnw package                 # JVM build of both
./mvnw package -Dnative        # native build of both
./mvnw package -Dnative -pl mole -am   # native mole only (the controller can stay on the JVM)
```

The controller's `measure` command measures what a mole costs this machine, for each toolkit (AWT, SWT, FFM) and mode (native, JVM, Leyden) that has been built: it starts 8 moles, plays them molecam's colours for a few seconds, as a camera would, and sees how much less memory the system has while they paint, which counts the window server and GPU memory a mole's own figures leave out (on a Mac that is most of it). Three rounds, keeping the median; a round where a mole never paints is tried again. Each result goes to `<module>/target/mole-footprint-<mode>.properties`, and molecam's default count uses the one for the toolkit and mode being launched, as long as it's newer than the build. If there isn't one, launch measures it first (about 20 seconds), and says so; it only falls back to an estimate when it can't measure. To measure ahead of time, run it from the repository root after building:

```
java -jar controller/target/quarkus-app/quarkus-run.jar measure            # every build not yet measured
java -jar controller/target/quarkus-app/quarkus-run.jar measure --all      # measure everything again
java -jar controller/target/quarkus-app/quarkus-run.jar measure --toolkit FFM --mode NATIVE,JVM
```

A native build of the whole project (`./mvnw package -Dnative`) runs it for the native moles at the end. It needs a display (`xvfb-run` on a headless Linux box), skips itself without one, and never fails the build; turn it off with `-Dmole.footprint.skip=true`. It takes about 20 seconds per toolkit and mode. Other programs using memory at the same time can skew it.

Native builds need [GraalVM Community 25 Innovation](https://github.com/graalvm/graalvm-ce-builds/releases) (GraalVM 25.1 or newer), because native AWT on macOS needs it; Mandrel and GraalVM 25.0.x would do on Linux and Windows. The easiest way is [mise](https://mise.jdx.dev): `mise.toml` pins GraalVM Community Innovation 5 (JDK 25.0.5.0.3), so in this directory `mise install` fetches it and sets `JAVA_HOME`, which is all Quarkus needs. (Run `mise trust` the first time.) Without mise, point `GRAALVM_HOME` at a GraalVM install. CI reads the GraalVM version from `mise.toml` too.

Quarkus comes from the core `io.quarkus:quarkus-bom` 4.0.0, as `quarkus-desktop-awt` needs Quarkus 4.0.0 and the 4.0.0 platform BOM isn't out yet.

`scripts/smoke-test.sh` checks a native build end to end: the native controller launches a grid of native moles, every window must appear, a mole that closes must be replaced, and stopping the controller must close them. It needs an X display and `xwininfo`; on a headless Linux box, run it as `xvfb-run scripts/smoke-test.sh`.

## How it works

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

- **The controller** works out the grid from the screen's size, starts one mole process per tile, and replaces moles as they close (though not one that crashes within a second of launch, so a broken build doesn't relaunch forever). In the games it is also the game: which mole is the target, and when the screen is full.
- **A mole** is a Quarkus app with one window. Its place and size come from system properties, so it can paint before it has talked to anyone, and it prints `mole-ready` once it has. The AWT mole (`mole`) plays the games; the SWT and FFM moles (`mole-swt`, `mole-ffm`) only show molecam's colours. They share `mole-feed`, which reads the controller's feed and runs the distributed ripple.
- **The feed** is a websocket per mole, on `127.0.0.1` only. In molecam it carries the mole's colour, three bytes a frame, from ffmpeg's one-pixel-per-mole picture; in every game it carries window offsets, so a mole knows where its window goes when the pointer chases it.
- **The ripple** is worked out by the controller (`--no-distributed`), or by the moles, which pass it on to their four neighbours by UDP on this machine, and the controller only says where the pointer is. When the controller stops, the websockets close, and so do the moles.

## The three modes

The moles run in three modes, each a different story about start-up speed. They all use the same controller, from the repository root; `--mode NATIVE`, `JVM` or `LEYDEN` (see [Native, JVM and Leyden](#native-jvm-and-leyden)) changes how fast the moles start, and Ctrl-C stops everything.

### Whack-a-mole

Run from the repository root, because the controller finds the mole under `mole/target/`:

```
java -jar controller/target/quarkus-app/quarkus-run.jar launch --count 12
```

The controller asks the OS how big the main screen is (CoreGraphics on macOS, X11 on Linux), so the grid fits a laptop, a monitor or a projector. Elsewhere, or with no display to ask, it assumes 1920x1080; `--screen-width` and `--screen-height` set it yourself.

`--count` is roughly how many slots you want. The controller works out the rows and columns, and rounds the count up to fill the last row, so 7 becomes a 3x3 grid of 9. By default each tile has the screen's aspect ratio. Add `--square` for square tiles; molecam's are always square.

15% of the slots start empty, chosen at random; `--sparseness 30` (or `moles.sparseness`) leaves 30% empty instead, and `--sparseness 0` none. Whenever a mole closes, a new one opens in a random empty slot, and the slot it left becomes empty. With no empty slots, the new mole takes the old one's place. Molecam leaves no slots empty, as every one is a pixel of the picture.

One mole is the target. It shows a mole, and clicking it closes it; the other moles show the Quarkus logo, and clicks on them do nothing. The target's replacement becomes the new target, so the target jumps to a random empty slot, and it's always a mole that has only just started. Replacements flash as they appear, with rings rippling out from the centre. The entrance only animates a window that is already showing, so it doesn't slow down the replacement.

In every game, the moles run away from the mouse pointer, and the push spreads to their neighbours as a ripple, like leaves on a pond when you run a hand through the water. The controller asks the OS where the pointer is, 30 times a second (CoreGraphics on macOS, `XQueryPointer` on Linux with X11; elsewhere the moles stay put). By default the moles work out the ripple among themselves (see below); with `--no-distributed` the controller works it out: every slot is held to its tile by a spring and joined to its four neighbours by more springs, the pointer pushes away the slots within one and a half tiles of it, and friction settles it. A mole goes at most 0.8 of a tile from home, so one chased far enough stops running and can be caught. In the games the ripple settles in about half a second, so the moles stay easy to click; in molecam the moles run further, up to a whole tile, and bounce for about two seconds, like water. To tune it, set `moles.ripple-push` (how hard the pointer pushes: 300 moves a mole under it about half a tile; molecam's is 450), `moles.ripple-max-reach` (in tiles: 0.8, and 1.0 in molecam) and `moles.ripple-damping` (higher settles sooner, with less bounce: 12, and 4 in molecam), or `MOLES_RIPPLE_PUSH`, `MOLES_RIPPLE_MAX_REACH` and `MOLES_RIPPLE_DAMPING`. Each mole connects to the controller's websocket (`mole.motion-url`; in molecam, the `mole.video-url` it gets its colour from) and moves its window to where it's told; only moles that move get a message. The moles keep still until they're all up, as moving hundreds of windows slows the opening of the rest. With the distributed ripple, the default (`--no-distributed` or `moles.ripple-distributed=false` turns it off), the moles work out the ripple among themselves instead: each mole runs its own spring, and tells its four neighbours where it is, by UDP on this machine (the mole in slot N listens on port 20000 plus N; `moles.ripple-port` changes the 20000). The controller only tells the moles near the pointer where it is. So the ripple you see is messages passing from process to process, and it stops at an empty slot, where there's no mole to pass it on. A mole at rest sleeps until a neighbour or the pointer wakes it. Each mole only knows where its neighbours were when they last sent, a frame ago at most, so in theory the ripple could be a little less smooth than the controller's when the machine is busy, though on a Mac it looks smoother. `--no-ripple` (or `moles.ripple=false`) keeps them still; `--wobble`, for measuring what moving windows costs, moves every window all the time instead (see [Comparing toolkits](#comparing-toolkits)).

### Mole apocalypse

Start the controller with the `apocalypse` profile:

```
java -Dquarkus.profile=apocalypse -jar controller/target/quarkus-app/quarkus-run.jar launch
```

(or set `QUARKUS_PROFILE=apocalypse`; for a native controller, put `-Dquarkus.profile=apocalypse` before `launch`). A row of moles appears along the bottom of the screen, one at a time, and new ones keep coming, filling the lowest gaps first so the moles rise up the screen. Every mole is a target: click them to close them. There's no timer: each new mole is launched as soon as the one before it has painted its window, so the moles come as fast as they can start. When the screen is full, it's game over, with your score. The GAME OVER screen ignores clicks, so frantic clicking doesn't hide your score; press Ctrl-C in the controller's terminal to finish. Its background is very transparent, so the moles show through; set `MOLE_GAME_OVER_BACKGROUND_OPACITY` (a percentage, default 20) to change that. On Linux, the transparency needs a compositing window manager.

Native moles start so fast that the screen fills in about a second and a half. With `--mode JVM` you get several seconds and a fighting chance.

The profile's settings are in `controller/src/main/resources/application.properties` (`%apocalypse.moles.*`). The controller passes the profile on to each mole, so moles have `%apocalypse` settings too, in `mole/src/main/resources/application.properties`; in mole apocalypse, new moles flash red.

### Molecam

Start the controller with the `molecam` profile, and the moles tile the screen, with no window borders or gaps, and together show your webcam:

```
java -Dquarkus.profile=molecam -jar controller/target/quarkus-app/quarkus-run.jar launch
```

Every mole is one pixel of the picture: one process, one window, one colour, the average of the part of the picture behind it. ffmpeg shrinks each frame to one pixel per mole, so a mole is sent just three bytes per frame, and there can be a lot of moles. Unless you say how many with `-n`, the controller picks as many as the machine can take: 40% of its memory, at what a mole of the toolkit and mode being launched costs this machine (measured; see [Build](#build)), no more than fit with tiles 48 pixels wide, and no more than 800. What a mole costs varies a lot: on an Apple Silicon Mac an AWT mole costs about 260 MB, nearly all of it GPU memory, and an FFM one about 8–20 MB (see [Comparing toolkits](#comparing-toolkits)), so the same Mac picks about 80 AWT moles, or 800 FFM ones, where the ceiling stops it. Hundreds of AWT moles have kernel-panicked a Mac, by filling its memory with GPU allocations; 529 FFM moles ran without trouble, at 41% of a core for WindowServer, but 1024 never all appear, however much memory there is. That's a fixed limit in macOS: IOSurface, the kernel service that holds windows' pixels, takes about 1020 clients across the whole system, and every mole is an app of its own, so moles and everything else with a window share them. With a browser, a chat app and the usual background helpers open, that leaves room for about 900–950 moles; a mole beyond that aborts with `unable to open IOSurface kernel service` and `1020 existing clients`, followed by a list of them, and its tile stays empty. That's why the default stops at 800. You can ask for more with `-n`, and closing other apps makes room for a few more, but no Mac will run much over 1000 moles. AWT moles get no video until they are all up, as painting slows hundreds of windows opening; SWT and FFM moles get theirs as soon as they connect, so the picture fills in while the rest start. A mole is only repainted when its colour changes by more than camera noise. How often colours go out depends on the toolkit, because each update repaints every mole that changed: AWT moles get at most 10 a second, from a camera at 15, as hundreds of them repainting load a Mac's GPU heavily; SWT and FFM moles hardly touch the GPU, so the camera runs at 30 and they get every frame. `--fps N` sets both (or `moles.camera.fps` and `moles.colour-fps`, `MOLES_CAMERA_FPS` and `MOLES_COLOUR_FPS`); colours never go out faster than the camera.

The controller reads the camera with [ffmpeg](https://ffmpeg.org) (which must be on the `PATH`), mirrors the picture, crops it to the shape of the grid, and averages it down to a pixel per mole. It serves each mole its pixel over a websocket, on `127.0.0.1` only. Each mole is started with a `-Dmole.video-url=ws://127.0.0.1:8765/video/<tile id>` and shows the colours it receives. A mole that can't keep up skips frames, without holding up the others. When the controller stops (Ctrl-C), the moles' connections close, and so do the moles. Nothing in molecam is a target.

Choosing the camera: `--camera DEVICE` (or `MOLES_CAMERA_DEVICE`), as ffmpeg names it. The defaults are `/dev/video0` with `v4l2` on Linux, and `0` with `avfoundation` on macOS; on Windows, name the camera yourself (`dshow`, for example `video=Integrated Camera`). The other settings are in the `moles.camera.*` configuration, which environment variables set (`MOLES_CAMERA_FORMAT`, `MOLES_CAMERA_INPUT_OPTIONS`, `MOLES_CAMERA_FPS`, `MOLES_CAMERA_MIRROR`), and `moles.video-port` (`MOLES_VIDEO_PORT`, default 8765). If ffmpeg can't open the camera with its defaults but lists what the camera supports (a wrong frame rate or size, say, or a pixel format), the controller picks a supported mode and tries again, unless you've set those options yourself. Some cameras need input options, such as `-framerate 30 -pixel_format uyvy422` for macOS. To try it without a camera, use ffmpeg's test pattern, which needs `-re` to run in real time: `MOLES_CAMERA_FORMAT=lavfi MOLES_CAMERA_INPUT_OPTIONS=-re MOLES_CAMERA_DEVICE="testsrc2=size=640x480:rate=15"`.

The profile also sets `--borderless`, `--gap 0`, `--square` and `--fill 70` (`moles.borderless`, `moles.gap`, `moles.square`, `moles.fill`): the picture covers the middle 70% of the screen each way, with as many moles as if it covered all of it, so its tiles are smaller and it looks sharper (`--fill 100` fills the screen); the tiles are square, and the windows butt up against each other, so the picture looks solid until the ripple slides them over each other. `--window-size 85` (`moles.window-size`) shrinks each window to 85% of its tile each way, in the middle, so the moles stand apart like the pixels of a screen. It picks how many moles as above; `--count` changes that. The moles are always on top but never take focus, so Ctrl-C still reaches the terminal you started it from.

With `--no-distributed --sparseness 20`, a fifth of the slots are empty, and the moles move to where the picture is interesting, so the detail gets more pixels than the plain parts (molecam's default sparseness is 0, as the distributed ripple keeps every mole in its slot and stops at empty ones). The count is of moles, so the empty slots come on top: for 800 moles there are slots for 1000, smaller ones. A slot is interesting if it differs from its neighbours (an edge) or from itself a moment ago (movement), averaged over about a second. A few times a second, the most interesting empty slots each take the nearest mole sitting somewhere duller, which jumps across and takes on its new slot's colour (gliding across looked better, but moving windows every frame of the way made a Mac too sluggish); no more than 2% of the moles set off at a time. An empty slot has to be 4 times as interesting as a mole's slot, plus 200, to take its mole, so small differences in the picture move nothing. While the mouse pointer is anywhere over the picture, no mole moves, so the only motion is the ripple; they start again once the pointer leaves the picture. An empty slot shows whatever is behind the moles. With the distributed ripple the moles stay in their slots, as each mole's part of the ripple is worked out from its own slot.

#### Comparing toolkits

On macOS every AWT mole sets up its own Metal pipeline, GPU command queues and back buffer, however little it draws, and hundreds of them have crashed a Mac's GPU. So molecam runs moles that draw with something else: `ffm` moles by default, on macOS and Linux, where they have been built; otherwise AWT ones, and it says why. Choose with `--toolkit` (or `moles.toolkit`):

- `awt`: the full mole, and the only one that plays the games, so they always use it.
- `swt`: an SWT window, which AppKit (macOS) or GTK (Linux) fills with its background colour.
- `ffm` (molecam's default): no toolkit. The mole makes an `NSWindow` (macOS) or X11 window (Linux) itself, through FFM, and changes its background colour; AppKit or the X server does the drawing. On macOS it never touches Metal itself.

These moles show molecam's colours and nothing else: no times, no clicks, no other games. Build them with the rest (`./mvnw package -Dnative`), or on their own with `./mvnw package -pl mole-swt,mole-ffm -am -Dnative`. JVM ones on macOS need the process's first thread, and the controller starts them with `-XstartOnFirstThread`.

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

## Entrances

The entrance is configurable. Moles inherit the controller's environment, so set environment variables before starting the controller:

| Variable | Default | Meaning |
|---|---|---|
| `MOLE_ENTRANCE_FLASH_COLOUR` | `#FFE066` | Colour the background flashes to, before fading back to black |
| `MOLE_ENTRANCE_FLASH_MILLIS` | `600` | How long the fade takes; `0` turns the flash off |
| `MOLE_ENTRANCE_RIPPLES_COLOUR` | `#4695EB` | Colour of the rings |
| `MOLE_ENTRANCE_RIPPLES_COUNT` | `1` | How many rings; `0` turns them off |
| `MOLE_ENTRANCE_RIPPLES_MILLIS` | `540` | How long each ring takes to spread out and fade |
| `MOLE_ENTRANCE_RIPPLES_INTERVAL_MILLIS` | `180` | Delay between one ring and the next |
| `MOLE_ENTRANCE_RIPPLES_WIDTH_PERCENT` | `7` | Starting thickness of a ring, as a percentage of the window's shorter side |
| `MOLE_ENTRANCE_FRAME_MILLIS` | `16` | Time between animation frames |

For example, `MOLE_ENTRANCE_RIPPLES_COUNT=6 MOLE_ENTRANCE_FLASH_MILLIS=0 java -jar controller/target/quarkus-app/quarkus-run.jar launch --sparseness 30`.

## Native, JVM and Leyden

If a native mole has been built, it's used automatically. Use `--mode JVM`, `--mode LEYDEN` (see Leyden, above) or `--mode NATIVE` to choose. Add `--dry-run` to print the commands instead of running them, and `--help` to see all options.

### Leyden

Leyden mode runs JVM moles with a JDK AOT cache ([JEP 483](https://openjdk.org/jeps/483) and successors, JDK 25), which Quarkus builds by recording a training run of the app. Build the mole with the `leyden` profile:

```
./mvnw verify -pl mole -am -Dleyden
```

This packages the mole as an `aot-jar`, then runs `MoleTrainingIT` while the JVM records what the mole does: the `training` profile makes it a target that makes its entrance and then clicks itself, so the recording covers a whole mole's life. Quarkus then writes the cache to `mole/target/quarkus-app/app.aot`. The training run opens a window, so it needs a display (on a headless Linux box, use `xvfb-run`).

Then launch with `--mode LEYDEN`. The cache only works on the exact JDK that built it, so run the controller with the same `java`. After a Leyden build, `--mode JVM` runs the same `aot-jar` without the cache, which Quarkus says is a little slower than its usual `fast-jar`; a normal build puts the `fast-jar` back.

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

1. **Press Ctrl-C.** The moles never take keyboard focus, so unless you've clicked on one, the controller's terminal still has it, and Ctrl-C stops the controller and closes the moles.
2. **If you've clicked on a mole,** press Cmd-Tab (Alt-Tab elsewhere) to switch back to your terminal, then Ctrl-C. Native moles aren't in the Cmd-Tab list, so the terminal is easy to find; its window stays hidden behind the moles, but it gets your keystrokes.
3. **If that doesn't work,** open a new terminal and stop the controller: on macOS, Cmd-Space opens Spotlight, which shows above the moles, to start Terminal. Type, even if you can't see it, `pkill -f quarkus-run.jar`. The moles close once the controller has gone; if any stay, `pkill -f mole.id=` closes them, as every mole is started with a `-Dmole.id`.
4. **As a last resort,** log out (Cmd-Shift-Q on macOS), or run the same `pkill` commands over `ssh` from another machine.

JVM moles on macOS each get a Dock icon, because the `java` launcher isn't an app bundle; native moles don't. Set `MOLE_MACOS_HIDE_DOCK_ICON=true` before starting the controller to keep JVM moles out of the Dock too.

## Notes

- On macOS, native moles stay out of the Dock and don't steal focus, thanks to an Info.plist embedded at build time (the `macos` profile in `mole/pom.xml`).
- The AWT moles haven't been tried on macOS yet. Native AWT on macOS needs GraalVM 25.1 or newer (pinned in `mise.toml`) and the Xcode Command Line Tools.
- Moles float above other windows, and a click on one registers even when another app is active.
- On Linux, AWT always talks to X11, so under Wayland the moles run through XWayland.
- Native moles need the AWT libraries (`lib*.so` on Linux, `lib*.dylib` on macOS) that the build puts next to the executable. On Linux they also need the system's X11 libraries; the [quarkus-desktop-awt docs](https://docs.quarkiverse.io/quarkus-desktop/dev/awt.html) list them.
