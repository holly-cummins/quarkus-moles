# Demo flow

A skeleton for showing the three modes in a talk. The arc is: **start-up speed is something you can see** (whack-a-mole),
**it changes the game** (mole apocalypse), and **it means you can have hundreds of processes** (molecam).

Everything is run from the repository root. Items marked `TODO` are for you to fill in: the story, the jokes and the
timings are yours.

- **Length:** TODO (suggested: about 10 minutes, 3 minutes a mode, plus the opening and close)
- **Audience:** TODO
- **Kit:** a laptop with a camera, the screen or projector you will really use, and `ffmpeg` on the `PATH`

## Before you go on

- [ ] Native build done (`./mvnw package -Dnative`), and a JVM one (`./mvnw package`); `mise install` first for GraalVM
- [ ] Screen set up as it will be on stage; the controller asks the OS how big it is, or use `--screen-width` and `--screen-height`
- [ ] Camera permission granted to the terminal (macOS asks the first time), and `--camera` known if the default camera is wrong
- [ ] The terminal you will type in is somewhere you can reach with Ctrl-C when moles cover the screen (see [the README](README.md#when-the-moles-cover-the-screen))
- [ ] Close other apps with windows: on a Mac, moles and everything else share a limit of about 1000 windows
- [ ] Rehearse once with the real commands below, to warm the disk cache and check nothing pops up on screen

Reset between parts: Ctrl-C in the controller's terminal. If a mole stays behind, `pkill -f 'mole[.]id='`.

## Opening: the claim (TODO: about 1 minute)

*Say:* Quarkus starts in milliseconds, but a number on a slide doesn't land. So here is a game where start-up time is
the whole point.

TODO: your hook. Possibly: what does "fast start-up" buy you, if the app only starts once a day?

## Part 1: Whack-a-mole (native, then JVM)

*Setup:* the idea is that every mole is a separate Quarkus app, with its own process and window.

```
java -jar controller/target/quarkus-app/quarkus-run.jar launch --count 12
```

*Do:*
1. Click the mole that shows a mole. It closes, and a replacement appears somewhere else, flashing, with a ring spreading out.
2. Point out the moles running away from the pointer, in a ripple.
3. Say that each of those is a **new process** that started, painted and connected, in the time between clicking and looking.

*Then switch to the JVM, to feel the difference:*

```
java -jar controller/target/quarkus-app/quarkus-run.jar launch --count 12 --mode JVM
```

*Numbers to quote* (a mole starting and painting, on a 10-core Linux box): native about 20 ms, Leyden 123–132 ms,
JVM 225–270 ms.

*The point:* TODO (suggested: the replacement keeps up with your click when it is native; on the JVM you notice the wait.)

*Fallback:* if the pointer ripple is jittery, `--no-ripple`.

## Part 2: Mole apocalypse (native, JVM, Leyden)

*Setup:* now the speed is the difficulty setting. Moles arrive faster than you can whack them, and when the screen is
full, the game is over.

```
java -Dquarkus.profile=apocalypse -jar controller/target/quarkus-app/quarkus-run.jar launch
```

*Do:*
1. Start native. Try to keep up. It will fill the screen in about **half a second to a second and a half**.
2. Say it is unwinnable. TODO: your score.
3. Run it again with `--mode JVM`: it takes **5.5–6.7 seconds** to fill the screen, so you have a fighting chance.
4. If there is time, `--mode LEYDEN` (which needs `./mvnw verify -pl mole -am -Dleyden` first): about **2.6–2.8 seconds**.

```
java -Dquarkus.profile=apocalypse -jar controller/target/quarkus-app/quarkus-run.jar launch --mode JVM
```

*The point:* TODO (suggested: the same code, three ways of running it: native, JVM and Leyden's ahead-of-time cache,
and what you get is a different game. Start-up is a feature, and you can feel the tradeoff.)

*Fallback:* the GAME OVER screen ignores clicks on purpose, so frantic clicking doesn't hide the score. Ctrl-C to finish.

## Part 3: Molecam (the payoff)

*Setup:* if a mole is that cheap, how many can there be? Let each one be a pixel.

```
java -Dquarkus.profile=molecam -jar controller/target/quarkus-app/quarkus-run.jar launch
```

*Do:*
1. Wait for the picture to fill in. TODO: say what is happening: every mole is a process, a window and a colour, the average of its part of the webcam picture.
2. Wave at the camera; move the pointer over the picture and watch the ripple.
3. Say how many moles there are. The controller prints it, and it works out as many as the machine can take.

*The point:* TODO (suggested: hundreds of live Quarkus apps, each a window, in the time it took to introduce them.)

*A good aside, if the audience wants depth:* the full AWT mole costs a Mac a lot of GPU memory per window, so
molecam uses a lighter FFM mole by default, which calls the OS's window API directly. See
[Comparing toolkits](README.md#comparing-toolkits) and `scripts/CompareToolkits.java`, which measures it.

*Fallbacks:*
- No camera: use ffmpeg's test picture (see [the README](README.md#molecam)):
  `MOLES_CAMERA_FORMAT=lavfi MOLES_CAMERA_INPUT_OPTIONS=-re MOLES_CAMERA_DEVICE="testsrc2=size=640x480:rate=15" java -Dquarkus.profile=molecam -jar controller/target/quarkus-app/quarkus-run.jar launch`
- Too many moles for the machine: `-n 200`.
- Picture slow to appear: molecam uses FFM moles by default, if they are built (`./mvnw package -pl mole-ffm -am -Dnative`); otherwise it falls back to AWT ones, which wait for every mole before showing any video, and it says so when it starts.

## Close (TODO: about 1 minute)

*Say:* TODO. Callbacks to the opening claim; what the audience should take away; where the code is.

- Repository: https://github.com/holly-cummins/quarkus-whack-a-mole-game
- TODO: slides, links, the question you want them to leave with

## Questions you may get

- *Does it work on Windows?* TODO
- *Could it be a web page?* TODO
