# Demo flow

A skeleton for showing the three modes in a talk. The arc is: **start-up speed is something you can see** (whack-a-mole),
**it can be too fast for human reflexes** (mole apocalypse), and **it means you can have hundreds of processes** (molecam).


## Before you go on

- [ ] Native build done (`./mvnw package -Dnative`), and a JVM one (`./mvnw package`); `mise install` first for GraalVM
- [ ] Camera permission granted to the terminal (macOS asks the first time)

Reset between parts: Ctrl-C in the controller's terminal. If a mole stays behind, `pkill -f 'mole[.]id='`.

## Part 1: Whack-a-mole (native, then JVM)

*Setup:* Every mole is a separate Quarkus app, with its own process and window.

```
java -jar controller/target/quarkus-app/quarkus-run.jar 
```

*Do:*
1. Click the mole that shows a mole. It closes, and a replacement appears somewhere else, flashing, with a ring spreading out.
2. Point out the moles running away from the pointer, in a ripple.
3. Say that each of those is a **new process** that started, painted and connected, in the time between clicking and looking.


## Part 2: Mole apocalypse (native, JVM, Leyden)

*Setup:* now the speed is the difficulty setting. Moles arrive faster than you can whack them, and when the screen is
full, the game is over.

```
java -Dquarkus.profile=apocalypse -jar controller/target/quarkus-app/quarkus-run.jar
```

*Do:*
1. Start native. Try to keep up. It will fill the screen rapidly.
3. Run it again with `--jvm`: it takes **5.5–6.7 seconds** to fill the screen, so the game is too easy.
4. If there is time, `--leyden` (which needs `./mvnw verify -pl mole-awt -am -Dleyden` first):

```
java -Dquarkus.profile=apocalypse -jar controller/target/quarkus-app/quarkus-run.jar --jvm
```

## Part 3: Molecam 

*Setup:* if a mole is that cheap, how many can there be? Let each one be a pixel.

```
java -Dquarkus.profile=molecam -jar controller/target/quarkus-app/quarkus-run.jar
```

*Do:*
1. Wait for the picture to fill in. Every mole is a process, a window and a colour, the average of its part of the webcam picture.
2. Wave at the camera.
3. Move the pointer over the picture and watch the ripple.
3. Say how many moles there are. The controller prints it, and it works out as many as the machine can take; the upper limit is the OS's 1020 window cap.

*A good aside:* the full AWT mole costs a Mac a lot of GPU memory per window, so
molecam uses a lighter FFM mole by default, which calls the OS's window API directly.
