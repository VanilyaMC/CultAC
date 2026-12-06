package ac.cult.cultac.checks;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class WorldSilenceTest {
    @Test
    void emptyListsChangeNothing() {
        assertSame(WorldSilence.NONE, WorldSilence.of(List.of(), List.of("PlayerReach")));
        assertSame(WorldSilence.NONE, WorldSilence.of(List.of("spawn"), List.of()));
        assertFalse(WorldSilence.NONE.silences("PlayerReach", "spawn"));
    }

    @Test
    void silencesOnlyNamedChecksInNamedWorlds() {
        WorldSilence silence = WorldSilence.of(List.of("spawn", " Maden "), List.of("playerreach", "PlayerHitboxes"));
        assertTrue(silence.silences("PlayerReach", "spawn"));
        assertTrue(silence.silences("PlayerHitboxes", "MADEN"));
        assertFalse(silence.silences("PlayerReach", "trap"));
        assertFalse(silence.silences("Simulation", "spawn"));
        assertFalse(silence.silences("PlayerReach", null));
        assertFalse(silence.silences(null, "spawn"));
        assertTrue(silence.names("PlayerReach"));
        assertFalse(silence.names("Simulation"));
    }
}
