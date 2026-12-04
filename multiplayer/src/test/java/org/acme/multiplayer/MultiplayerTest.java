package org.acme.multiplayer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class MultiplayerTest {

    @Test
    void aMoleIsFoundByItsId() {
        List<String> command = List.of("mole", "-Dmole.id=1", "-Dmole.x=0");
        assertTrue(Moles.isMole(command, 1));
        assertFalse(Moles.isMole(command, 11));
    }

    @Test
    void theGameOverScreenIsNotAMole() {
        assertFalse(Moles.isMole(List.of("mole", "-Dmole.id=1", "-Dmole.role=GAME_OVER"), 1));
    }

    @Test
    void theQrCodeIsAPng() {
        byte[] png = Qr.png("https://example.ngrok-free.app/mole/3");
        assertArrayEquals(new byte[] { (byte) 0x89, 'P', 'N', 'G' }, java.util.Arrays.copyOf(png, 4));
    }

    @Test
    void theTunnelIsTheHttpsOne() {
        String json = """
                {"tunnels":[{"public_url":"http://a.ngrok-free.app"},{"public_url":"https://a.ngrok-free.app/"}]}""";
        assertEquals(Optional.of("https://a.ngrok-free.app"), PublicUrl.choose(json));
        assertEquals(Optional.empty(), PublicUrl.choose("{\"tunnels\":[]}"));
    }
}
