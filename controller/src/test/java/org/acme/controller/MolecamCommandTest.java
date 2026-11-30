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
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--screen-width", "1920", "--screen-height", "1080",
            "--camera", "/dev/video7", "--video-mode", "video" })
    void tilesTheScreenWithBorderlessVideoMoles(LaunchResult result) {
        List<String> moles = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
        // 16 slots of 480x270, with no gaps, fill the screen
        assertEquals(16, moles.size(), String.join("\n", moles));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.borderless=true")));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.video-url=ws://127.0.0.1:8765/video/")));
        assertTrue(moles.get(5).contains("-Dmole.video-url=ws://127.0.0.1:8765/video/5 "), moles.get(5));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.target=false")));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.width=480 -Dmole.height=270")));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dquarkus.profile=molecam")));

        String ffmpeg = result.getOutputStream().stream().filter(line -> line.startsWith("ffmpeg ")).findFirst()
                .orElseThrow();
        assertTrue(ffmpeg.contains("-i /dev/video7"), ffmpeg);
        assertTrue(ffmpeg.contains("hflip,fps=15,scale=1920:1080:force_original_aspect_ratio=increase,crop=1920:1080"),
                ffmpeg);
    }

    @Test
    @Launch({ "launch", "--dry-run", "--mode", "NATIVE", "--screen-width", "1920", "--screen-height", "1080",
            "--camera", "/dev/video7", "-n", "12" })
    void colourIsTheDefaultAndGivesEachMoleOnePixel(LaunchResult result) {
        List<String> moles = result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
        assertEquals(12, moles.size(), String.join("\n", moles));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.video-colour=true")));
        assertTrue(moles.stream().allMatch(line -> line.contains("-Dmole.borderless=true")));

        // 12 slots pack best as 3 columns and 4 rows of 480x270, 1440x1080 in all, so ffmpeg crops the picture to that shape
        // and shrinks it to 3x4, averaging
        String ffmpeg = result.getOutputStream().stream().filter(line -> line.startsWith("ffmpeg ")).findFirst()
                .orElseThrow();
        assertTrue(ffmpeg.contains("scale=3:4:flags=area"), ffmpeg);
        assertTrue(ffmpeg.contains("crop='min(iw,ih*1440/1080)':'min(ih,iw*1080/1440)'"), ffmpeg);
    }
}
