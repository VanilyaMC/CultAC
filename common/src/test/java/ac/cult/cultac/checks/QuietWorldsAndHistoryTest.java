package ac.cult.cultac.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ac.cult.cultac.bedrock.replay.offline.OfflineCultTestBootstrap;
import ac.cult.cultac.bedrock.replay.offline.OfflinePlayers;
import ac.cult.cultac.player.CultPlayer;
import ac.cult.cultac.protocol.value.Vec3d;
import ac.cult.cultac.utils.math.Vec3;
import ac.grim.grimac.api.config.ConfigManager;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** config.yml's {@code silent-in-worlds} and {@code history.min-flag-interval-ms}, on a real check of a real player. */
class QuietWorldsAndHistoryTest {
    private static final Vec3 SAFE = new Vec3(4, 64, 2);

    @BeforeAll
    static void bootstrap() {
        OfflineCultTestBootstrap.installConfig();
    }

    private static final class WorldProbe extends Check {
        String world = "trap";

        WorldProbe(CultPlayer player) {
            super(player, CheckInfo.builder().name("QuietProbe").stableKey("cult.test.quiet_probe").build());
        }

        @Override
        @Nullable String worldNameForSilence() {
            return world;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ConfigManager config(List<String> worlds, List<String> checks, int intervalMs) {
        ConfigManager config = mock(ConfigManager.class);
        when(config.getBooleanElse(anyString(), anyBoolean())).thenAnswer(i -> i.getArgument(1));
        when(config.getIntElse(anyString(), anyInt())).thenAnswer(i -> i.getArgument(1));
        when(config.getIntElse(eq("history.min-flag-interval-ms"), anyInt())).thenReturn(intervalMs);
        when(config.getDoubleElse(anyString(), anyDouble())).thenAnswer(i -> i.getArgument(1));
        when(config.getStringElse(anyString(), anyString())).thenAnswer(i -> i.getArgument(1));
        when(config.getStringListElse(anyString(), any())).thenAnswer(i -> i.getArgument(1));
        when(config.getStringListElse(eq(WorldSilence.WORLDS_KEY), any())).thenReturn((List) worlds);
        when(config.getStringListElse(eq(WorldSilence.CHECKS_KEY), any())).thenReturn((List) checks);
        return config;
    }

    @Test
    void aNamedCheckRecordsNoFlagInAListedWorldOnly() {
        OfflinePlayers.withSafePlayer(SAFE, player -> {
            WorldProbe check = new WorldProbe(player);
            check.reload(config(List.of("spawn", "maden", "afk"), List.of("QuietProbe"), 0));

            check.world = "spawn";
            assertFalse(check.flag("x"), "silent in spawn");
            assertEquals(0, check.getViolations());
            check.world = "MADEN";
            assertFalse(check.flag("x"), "world names match without case");

            check.world = "trap";
            assertTrue(check.flag("x"), "records in trap");
            assertEquals(1, check.getViolations());

            check.world = null;
            assertTrue(check.flag("x"), "no world known: records");
        });
    }

    @Test
    void aCheckThatIsNotNamedKeepsFlaggingInTheListedWorld() {
        OfflinePlayers.withSafePlayer(SAFE, player -> {
            WorldProbe check = new WorldProbe(player);
            check.reload(config(List.of("spawn"), List.of("PlayerReach"), 0));
            check.world = "spawn";
            assertTrue(check.flag("x"));
        });
    }

    @Test
    void theHistoryIntervalLeavesOnlyExtraRowsOutAndNeverTheFlag() throws Exception {
        OfflinePlayers.withSafePlayer(SAFE, player -> {
            WorldProbe check = new WorldProbe(player);
            check.reload(config(List.of(), List.of(), 0));
            assertTrue(check.historyDue());
            assertTrue(check.historyDue(), "0 stores every flag");

            check.reload(config(List.of(), List.of(), 60_000));
            assertTrue(check.historyDue(), "first row of the interval");
            assertFalse(check.historyDue(), "second row inside the interval");
            assertFalse(check.historyDue());
            // The flag itself, its violation count and alert path do not depend on the row.
            assertTrue(check.flag("x"));
            assertTrue(check.flag("x"));
            assertEquals(2, check.getViolations());
        });
    }
}
