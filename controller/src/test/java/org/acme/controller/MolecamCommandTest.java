package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.junit.main.Launch;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainTest;
import org.junit.jupiter.api.Test;

@QuarkusMainTest
@TestProfile(MolecamProfile.class)
class MolecamCommandTest {

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--toolkit", "awt", "--screen-width", "1920",
            "--screen-height", "1080", "--camera", "/dev/video7", "--sparseness", "0", "-n", "16" })
    void tilesTheScreenWithBorderlessMoles(LaunchResult result) {
        List<String> moles = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
        // 16 slots of 480x270, with no gaps, fill the screen; each window is 70% of its tile each way, in the middle
        assertEquals(16, moles.size(), String.join("\n", moles));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.borderless=true")));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.video-url=ws://127.0.0.1:8765/video/")));
        assertTrue(moles.get(5).contains("-Dmole.video-url=ws://127.0.0.1:8765/video/5 "), moles.get(5));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.target=false")));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.width=336 -Dmole.height=189")));
        assertTrue(moles.get(5).contains("-Dmole.x=552 -Dmole.y=310 "), moles.get(5));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dquarkus.profile=molecam")));

        String ffmpeg = result.getOutputStream().stream().filter(line -> line.startsWith("ffmpeg ")).findFirst()
                .orElseThrow();
        assertTrue(ffmpeg.contains("-i /dev/video7"), ffmpeg);
        assertTrue(ffmpeg.contains("hflip,fps=15,crop='min(iw,ih*1920/1080)':'min(ih,iw*1080/1920)',scale=4:4:flags=area"),
                ffmpeg);
    }

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--screen-width", "1920", "--screen-height", "1080",
            "--camera", "/dev/video7", "--sparseness", "0", "-n", "12", "--window-size", "100" })
    void eachMoleIsOnePixel(LaunchResult result) {
        List<String> moles = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
        assertEquals(12, moles.size(), String.join("\n", moles));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.borderless=true")));

        // 12 slots pack best as 3 columns and 4 rows of 480x270, 1440x1080 in all, so ffmpeg crops the picture to that shape
        // and shrinks it to 3x4, averaging
        String ffmpeg = result.getOutputStream().stream().filter(line -> line.startsWith("ffmpeg ")).findFirst()
                .orElseThrow();
        assertTrue(ffmpeg.contains("scale=3:4:flags=area"), ffmpeg);
        assertTrue(ffmpeg.contains("crop='min(iw,ih*1440/1080)':'min(ih,iw*1080/1440)'"), ffmpeg);
    }

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--toolkit", "ffm", "--camera", "/dev/video7", "--sparseness", "0", "-n", "4" })
    void ffmMolesRunTheirOwnExecutable(LaunchResult result) {
        List<String> moles = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
        assertEquals(4, moles.size(), String.join("\n", moles));
        assertTrue(moles.stream().allMatch(line -> line.startsWith("mole-ffm/target/mole-ffm-1.0.0-SNAPSHOT-runner ")),
                moles.getFirst());
        // They hardly touch the GPU, so the camera runs faster than for AWT moles
        assertTrue(ffmpeg(result).contains(",fps=30,"), ffmpeg(result));
    }

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--toolkit", "ffm", "--fps", "24", "--camera", "/dev/video7", "--sparseness", "0",
            "-n", "4" })
    void theFrameRateCanBeChosen(LaunchResult result) {
        assertTrue(ffmpeg(result).contains(",fps=24,"), ffmpeg(result));
    }

    private static String ffmpeg(LaunchResult result) {
        return result.getOutputStream().stream().filter(line -> line.startsWith("ffmpeg ")).findFirst().orElseThrow();
    }

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "JVM", "--toolkit", "swt", "--camera", "/dev/video7", "--sparseness", "0", "-n", "4" })
    void jvmSwtMolesGetNativeAccess(LaunchResult result) {
        String mole = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).findFirst()
                .orElseThrow();
        assertTrue(mole.contains(" --enable-native-access=ALL-UNNAMED "), mole);
        assertTrue(mole.endsWith(" -jar mole-swt/target/quarkus-app/quarkus-run.jar"), mole);
    }

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--toolkit", "ffm", "--screen-width", "1920",
            "--screen-height", "1080", "--camera", "/dev/video7", "--sparseness", "0", "-n", "16", "--window-size", "100" })
    void windowsCanFillTheirTiles(LaunchResult result) {
        List<String> moles = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.width=480 -Dmole.height=270")));
    }

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--toolkit", "ffm", "--screen-width", "1920",
            "--screen-height", "1080", "--camera", "/dev/video7", "-n", "16" })
    void aFifthOfTheSlotsAreLeftForTheMolesToMoveInto(LaunchResult result) {
        List<String> moles = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
        // 16 moles, and slots for 20: a 4 x 5 grid of 16:9 tiles, which ffmpeg shrinks the picture to
        assertEquals(16, moles.size(), String.join("\n", moles));
        String ffmpeg = result.getOutputStream().stream().filter(line -> line.startsWith("ffmpeg ")).findFirst()
                .orElseThrow();
        assertTrue(ffmpeg.contains("scale=4:5:flags=area"), ffmpeg);
    }
}
