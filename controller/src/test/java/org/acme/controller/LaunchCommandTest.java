package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import io.quarkus.test.junit.main.Launch;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainTest;
import org.junit.jupiter.api.Test;

@QuarkusMainTest
class LaunchCommandTest {

    @Test
    @Launch({ "launch", "--dry-run", "--native", "--count", "4",
            "--screen-width", "400", "--screen-height", "300", "--gap", "0", "--sparseness", "0" })
    void dryRunPrintsOneCommandPerTile(LaunchResult result) {
        var lines = moleCommands(result);
        assertEquals(4, lines.size());
        assertTrue(lines.get(3).contains("-Dmole.id=3 -Dmole.x=200 -Dmole.y=150 -Dmole.width=200 -Dmole.height=150"),
                lines.get(3));
        assertTrue(lines.get(3).matches(".* -Dmole\\.spawned-at=\\d{16}( .*)?"), lines.get(3));
    }

    @Test
    @Launch({ "--dry-run", "--native", "--count", "4",
            "--screen-width", "400", "--screen-height", "300", "--gap", "0", "--sparseness", "0" })
    void launchIsTheDefaultCommand(LaunchResult result) {
        assertEquals(0, result.exitCode());
        assertEquals(4, moleCommands(result).size());
        assertTrue(moleCommands(result).get(3).contains("-Dmole.x=200 -Dmole.y=150"), result.getOutput());
    }

    @Test
    @Launch(value = { "launch", "--dry-run", "--native", "--jvm" }, exitCode = 2)
    void onlyOneModeAtATime(LaunchResult result) {
        assertTrue(result.getErrorOutput().contains("Choose one of --native, --jvm and --leyden"),
                result.getErrorOutput());
    }

    @Test
    @Launch({ "launch", "--dry-run", "--native", "--count", "4", "--wobble" })
    void movingMolesInAGameConnectForWhereToBe(LaunchResult result) {
        assertTrue(moleCommands(result).stream()
                .allMatch(line -> line.contains("-Dmole.motion-url=ws://127.0.0.1:8765/video/")
                        && !line.contains("-Dmole.video-url")),
                String.join("\n", moleCommands(result)));
    }

    @Test
    @Launch(value = { "launch", "--dry-run", "--ffm" }, exitCode = 2)
    void ffmMolesOnlyShowMolecamsColours(LaunchResult result) {
        assertTrue(result.getErrorOutput().contains("FFM moles can only show molecam's colours"),
                result.getErrorOutput());
    }

    @Test
    @Launch({ "launch", "--dry-run", "--native", "--count", "12" })
    void exactlyOneMoleIsTheTarget(LaunchResult result) {
        assertEquals(1, moleCommands(result).stream().filter(line -> line.contains("-Dmole.target=true")).count());
        assertTrue(moleCommands(result).stream().allMatch(line -> line.contains("-Dmole.replacement=false")));
    }

    @Test
    @Launch({ "launch", "--dry-run", "--native", "--count", "7", "--sparseness", "0" })
    void countIsRoundedUpToFillTheGrid(LaunchResult result) {
        assertEquals(9, moleCommands(result).size());
    }

    @Test
    @Launch({ "launch", "--dry-run", "--native", "--count", "12" })
    void fifteenPercentOfSlotsStartEmpty(LaunchResult result) {
        // 15% of 12 is 1.8, which rounds to 2
        assertEquals(10, moleCommands(result).size());
    }

    @Test
    @Launch({ "launch", "--dry-run", "--native", "--count", "12", "--sparseness", "25" })
    void sparsenessLeavesSlotsEmpty(LaunchResult result) {
        assertEquals(9, moleCommands(result).size());
    }

    @Test
    @Launch(value = { "launch", "--dry-run", "--count", "12", "--sparseness", "150" }, exitCode = 2)
    void sparsenessMustBeAPercentage(LaunchResult result) {
        assertTrue(result.getErrorOutput().contains("percentage"), result.getErrorOutput());
    }

    @Test
    @Launch({ "launch", "--dry-run", "--leyden", "--count", "1" })
    void leydenMoleUsesTheAotCache(LaunchResult result) {
        String command = moleCommands(result).getFirst();
        assertTrue(command.contains(" -XX:AOTCache=mole-awt/target/quarkus-app/app.aot "), command);
        assertTrue(command.contains(" -XX:TieredStopAtLevel=1 -XX:+UseSerialGC -XX:-UsePerfData "), command);
        assertTrue(command.endsWith(" -jar mole-awt/target/quarkus-app/quarkus-run.jar"), command);
    }

    private static List<String> moleCommands(LaunchResult result) {
        return result.getOutputStream().stream().filter(line -> line.contains("-Dmole.id=")).toList();
    }

    @Test
    @Launch({ "launch", "--dry-run", "--jvm", "--swt", "--screen-width", "1000", "--screen-height", "800" })
    void swtMolesPlayWhackAMole(LaunchResult result) {
        List<String> moles = moleCommands(result);
        assertFalse(moles.isEmpty(), result.getOutput());
        assertTrue(moles.getFirst().endsWith(" -jar mole-swt/target/quarkus-app/quarkus-run.jar"), moles.getFirst());
    }

    @Test
    @Launch({ "measure", "--native" })
    void measuringNeverFails(LaunchResult result) {
        // Run from the controller module, so there are no moles to measure; on a machine without a display, it says so
        assertTrue(result.getOutput().contains("[mole-footprint]"), result.getOutput());
    }
}
