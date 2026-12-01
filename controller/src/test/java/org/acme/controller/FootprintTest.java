package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FootprintTest {

    @Test
    void eachToolkitAndModeHasItsOwnMeasurement() {
        assertEquals(Path.of("mole-ffm/target/mole-footprint-native.properties"),
                Footprint.file(Toolkit.FFM, MoleLauncher.Mode.NATIVE));
        assertEquals(Path.of("mole-awt/target/mole-footprint-leyden.properties"),
                Footprint.file(Toolkit.AWT, MoleLauncher.Mode.LEYDEN));
        assertEquals(Path.of("mole-swt/target/quarkus-app/quarkus-run.jar"),
                Footprint.build(Toolkit.SWT, MoleLauncher.Mode.JVM));
        assertEquals(MoleLauncher.AOT_CACHE, Footprint.build(Toolkit.AWT, MoleLauncher.Mode.LEYDEN));
    }

    @Test
    void onlyAwtMolesHaveALeydenBuild() {
        assertTrue(!Footprint.built(Toolkit.FFM, MoleLauncher.Mode.LEYDEN));
    }

    @Test
    void aMeasurementIsUsed(@TempDir Path dir) throws Exception {
        Path build = Files.writeString(dir.resolve("mole-runner"), "");
        Path footprint = Files.writeString(dir.resolve("mole-footprint-native.properties"), "bytes-per-mole=314572800\n");
        Files.setLastModifiedTime(build, FileTime.fromMillis(1000));
        assertEquals(300L << 20, Footprint.read(footprint, build).getAsLong());
    }

    @Test
    void aMeasurementOlderThanTheBuildIsIgnored(@TempDir Path dir) throws Exception {
        Path footprint = Files.writeString(dir.resolve("mole-footprint-native.properties"), "bytes-per-mole=314572800\n");
        Path build = Files.writeString(dir.resolve("mole-runner"), "");
        Files.setLastModifiedTime(footprint, FileTime.fromMillis(1000));
        assertTrue(Footprint.read(footprint, build).isEmpty());
        assertTrue(Footprint.read(dir.resolve("missing"), build).isEmpty());
    }

    @Test
    void readsLinuxAvailableMemory() {
        assertEquals(2048L * 1024, Footprint.linuxAvailable("MemTotal: 9999 kB\nMemAvailable:    2048 kB\n"));
    }

    @Test
    void readsMacAvailableMemory() {
        String vmStat = """
                Mach Virtual Memory Statistics: (page size of 16384 bytes)
                Pages free:                               10.
                Pages active:                            999.
                Pages inactive:                           20.
                Pages speculative:                         5.
                """;
        assertEquals(35L * 16384, Footprint.macAvailable(vmStat));
    }
}
