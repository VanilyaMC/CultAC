package ac.cult.cultac.checks;

import ac.grim.grimac.api.config.ConfigManager;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * config.yml's {@code silent-in-worlds}: combat checks the operator names record no flag in worlds where nobody can
 * fight. Movement, breaking, placing and packet checks are not affected unless the operator lists them; the default
 * lists nothing, so behaviour is unchanged until the operator opts in.
 */
public final class WorldSilence {
    public static final String WORLDS_KEY = "silent-in-worlds.worlds";
    public static final String CHECKS_KEY = "silent-in-worlds.checks";
    public static final WorldSilence NONE = new WorldSilence(Set.of(), Set.of());

    private final Set<String> worlds;
    private final Set<String> checks;

    private WorldSilence(Set<String> worlds, Set<String> checks) {
        this.worlds = worlds;
        this.checks = checks;
    }

    public static @NotNull WorldSilence from(@NotNull ConfigManager config) {
        return of(
                config.getStringListElse(WORLDS_KEY, List.of()),
                config.getStringListElse(CHECKS_KEY, List.of()));
    }

    public static @NotNull WorldSilence of(@NotNull List<String> worlds, @NotNull List<String> checks) {
        Set<String> w = lower(worlds);
        Set<String> c = lower(checks);
        return w.isEmpty() || c.isEmpty() ? NONE : new WorldSilence(w, c);
    }

    /** Whether {@code checkName} records no flag while its player is in {@code worldName}. */
    public boolean silences(@Nullable String checkName, @Nullable String worldName) {
        if (this == NONE || checkName == null || worldName == null) return false;
        return checks.contains(checkName.toLowerCase(Locale.ROOT)) && worlds.contains(worldName.toLowerCase(Locale.ROOT));
    }

    /** Whether the check is named at all, so a caller can skip the world lookup for every other check. */
    public boolean names(@Nullable String checkName) {
        return this != NONE && checkName != null && checks.contains(checkName.toLowerCase(Locale.ROOT));
    }

    private static Set<String> lower(List<String> values) {
        Set<String> out = new HashSet<>();
        for (String value : values) {
            if (value == null) continue;
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) out.add(trimmed.toLowerCase(Locale.ROOT));
        }
        return Set.copyOf(out);
    }
}
