package ac.cult.cultac.checks.impl.prediction;

import ac.cult.cultac.CultAPI;
import ac.cult.cultac.checks.Check;
import ac.cult.cultac.checks.impl.prediction.checks.psuedo.ElytraPseudo;
import ac.cult.cultac.checks.impl.prediction.checks.psuedo.Speed;
import ac.cult.cultac.checks.impl.prediction.checks.psuedo.Strafe;
import ac.cult.cultac.checks.impl.prediction.checks.psuedo.VerticalOffset;
import ac.cult.cultac.player.CultPlayer;
import ac.grim.grimac.api.config.ConfigManager;
import java.util.List;

/**
 * Small movement offsets while fall flying (elytra, also with a firework boost or levitation), in a riptide spin, and
 * in the first ticks after either ends do not flag.
 *
 * <p>Live data (2026-11-13 to 2026-11-17): every Elytra flag came with a Simulation flag on the same tick, with
 * offsets from 0.002 to 0.22 that fade by the glide drag, the shape of a velocity the client carries and the
 * prediction lost, not of a client that adds speed. At {@code immediate-setback-threshold: 0.1} and
 * {@code max-advantage: 1} such a flight was set back several times, and the Simulation flags put players under an
 * automatic control.
 *
 * <p>A tick passes only when all its flags are offset flags (Elytra, VerticalOffset, Speed, Strafe), its offset is
 * below {@code Simulation.glide-tolerance}, and the passed offsets, leaking {@code glide-tolerance-leak} a tick, stay
 * within {@code glide-tolerance-budget}. A client that adds speed in flight goes over one of the two within ticks and
 * flags as before; ElytraA-J (gliding without a jump, from the ground, too often) are not touched.
 *
 * <p>This is enforcement lenience, not an engine fix: the flags stay on the result, so the engine and its tests see
 * the same verdicts; {@link FlagCaller} and {@link OffsetHandler} skip a passed tick. The source of the offsets is
 * still to be found with a packet log of a real flight.
 */
public final class GlideTolerance {
    public static final double DEFAULT_TOLERANCE = 0.25;
    public static final double DEFAULT_BUDGET = 1.5;
    public static final double DEFAULT_LEAK = 0.05;
    public static final int DEFAULT_TICKS_AFTER = 5;

    private static final List<Class<? extends Check>> OFFSET_FLAGS =
            List.of(ElytraPseudo.class, VerticalOffset.class, Speed.class, Strafe.class);

    /**
     * The tolerance settings, from the {@code Simulation} section. {@code fadingOnly}
     * ({@code Simulation.glide-tolerance-fading-only}, default {@code false}, which keeps the earlier behaviour): a
     * flagged tick passes only when its offset is below the one of the flagged tick before it (a rejected tick and clean ticks
     * between do not end the run), and a new run starts only once the budget has leaked away. Without it a steady offset up to {@code leak} a tick passes for as long as the flight lasts.
     */
    public record Settings(
            double tolerance,
            double budget,
            double leak,
            int ticksAfter,
            boolean fadingOnly,
            double fadingSlack,
            double fadingFloor,
            double startBudget,
            double startLeak) {
        public static final Settings DEFAULTS =
                new Settings(DEFAULT_TOLERANCE, DEFAULT_BUDGET, DEFAULT_LEAK, DEFAULT_TICKS_AFTER, false, 0.0D, 0.0D, 0.0D, 0.0D);

        public Settings(double tolerance, double budget, double leak, int ticksAfter) {
            this(tolerance, budget, leak, ticksAfter, false, 0.0D, 0.0D, 0.0D, 0.0D);
        }

        public Settings(double tolerance, double budget, double leak, int ticksAfter, boolean fadingOnly) {
            this(tolerance, budget, leak, ticksAfter, fadingOnly, 0.0D, 0.0D, 0.0D, 0.0D);
        }

        public Settings(
                double tolerance, double budget, double leak, int ticksAfter, boolean fadingOnly, double fadingSlack) {
            this(tolerance, budget, leak, ticksAfter, fadingOnly, fadingSlack, 0.0D, 0.0D, 0.0D);
        }

        public Settings(
                double tolerance,
                double budget,
                double leak,
                int ticksAfter,
                boolean fadingOnly,
                double fadingSlack,
                double fadingFloor) {
            this(tolerance, budget, leak, ticksAfter, fadingOnly, fadingSlack, fadingFloor, 0.0D, 0.0D);
        }

        static Settings from(ConfigManager config) {
            return new Settings(
                    config.getDoubleElse("Simulation.glide-tolerance", DEFAULT_TOLERANCE),
                    config.getDoubleElse("Simulation.glide-tolerance-budget", DEFAULT_BUDGET),
                    config.getDoubleElse("Simulation.glide-tolerance-leak", DEFAULT_LEAK),
                    config.getIntElse("Simulation.glide-tolerance-ticks-after", DEFAULT_TICKS_AFTER),
                    config.getBooleanElse("Simulation.glide-tolerance-fading-only", false),
                    Math.max(0.0D, config.getDoubleElse("Simulation.glide-tolerance-fading-slack", 0.0D)),
                    Math.max(0.0D, config.getDoubleElse("Simulation.glide-tolerance-fading-floor", 0.0D)),
                    Math.max(0.0D, config.getDoubleElse("Simulation.glide-tolerance-start-budget", 0.0D)),
                    Math.max(0.0D, config.getDoubleElse("Simulation.glide-tolerance-start-leak", 0.0D)));
        }

        /** Whether {@code offset} fades from {@code previous}: below it, or up to {@code fadingSlack} above it. */
        boolean fades(double offset, double previous) {
            return fadingSlack > 0.0D ? offset <= previous * (1.0D + fadingSlack) : offset < previous;
        }
    }

    /** What the glide starts have used of {@code startBudget}; it leaks {@code startLeak} a tick on its own. */
    private double startUsed;

    private int ticksSinceGlide = Integer.MAX_VALUE;
    private double used;
    private boolean exhausted;
    /**
     * The offset of the last tick that flagged with offset flags only, whether or not it passed, and the ticks since: a
     * fading run compares each flagged tick against it. A rejected tick does not end the run (a firework boost is one
     * larger offset, the ticks after it fade again), and neither does a clean tick between flagged ones.
     */
    private double lastFlaggedOffset;

    private int ticksSinceFlagged = Integer.MAX_VALUE;

    /** Whether the tick before was a glide tick: the first glide tick after a pause starts a new glide. */
    private boolean previousGlide;

    /** Flagged ticks in a row that did not fall below the one before (the slack lets one pass, never a steady offset). */
    private int flatStreak;

    private Settings settings = Settings.DEFAULTS;

    /**
     * One predicted movement tick. {@code glideTick}: the tick was fall flying or in a riptide spin.
     * {@code onlyOffsetFlags}: the tick flagged, with offset flags only. Returns whether the flags are tolerated.
     */
    public boolean tolerate(boolean glideTick, boolean onlyOffsetFlags, double offset, Settings settings) {
        // A glide that starts again (a hop with the elytra on, a glide that lands and starts at once) leaves the same
        // start offset every time (VanilyaTV, 2026-12-06 17:14: 0.110825 and 0.134967 over and over); it is a new run
        // and may start while the budget still holds part of the last one. The budget and its leak still bound it.
        boolean glideStart = glideTick && !previousGlide;
        previousGlide = glideTick;
        if (glideTick) {
            ticksSinceGlide = 0;
        } else if (ticksSinceGlide != Integer.MAX_VALUE) {
            ticksSinceGlide++;
        }
        used = Math.max(0.0D, used - settings.leak());
        startUsed = Math.max(0.0D, startUsed - settings.startLeak());
        if (used == 0.0D) exhausted = false;
        boolean runContinues = !glideStart && ticksSinceFlagged <= settings.ticksAfter();
        double previousOffset = lastFlaggedOffset;
        if (onlyOffsetFlags) {
            ticksSinceFlagged = 0;
            lastFlaggedOffset = offset;
            flatStreak = runContinues && !(offset < previousOffset) ? flatStreak + 1 : 0;
        } else if (ticksSinceFlagged != Integer.MAX_VALUE) {
            ticksSinceFlagged++;
        }
        if (!onlyOffsetFlags || ticksSinceGlide > settings.ticksAfter()) return false;
        if (settings.startBudget() > 0.0D && settings.startLeak() > 0.0D && glideStart && offset < settings.tolerance()) {
            // A glide that starts leaves the same start offset every time; it has a budget of its own so that the
            // main budget, and the ceiling it sets for a client that adds speed, stay where they are.
            if (startUsed + offset <= settings.startBudget()) {
                startUsed += offset;
                return true;
            }
        }
        if (exhausted || !(offset < settings.tolerance())) return false;
        // A real client's glide leaves a steady offset of about 0.0014 a tick (VanilyaTV on CultAC fa6645f, 2026-12-06,
        // 16:24:41-16:24:52): it does not fade, and below the floor it does not need to.
        boolean belowFloor = settings.fadingFloor() > 0.0D && offset <= settings.fadingFloor();
        if (settings.fadingOnly() && !belowFloor) {
            // A run fades tick on tick; one that does not is an offset the client keeps adding. A new run needs the
            // budget the last one spent to have leaked away, so runs cannot follow each other without a pause.
            if (runContinues ? !settings.fades(offset, previousOffset) : !glideStart && used > 0.0D) return false;
            // The slack is for the noise of one tick; two ticks in a row that do not fall are a steady offset.
            if (runContinues && flatStreak > 1) return false;
        }
        if (used + offset > settings.budget()) {
            // Spent: nothing more passes until the tolerated offsets have leaked away.
            exhausted = true;
            return false;
        }
        used += offset;
        return true;
    }

    /** A respawn or a new level: the last flight is over. */
    public void reset() {
        ticksSinceGlide = Integer.MAX_VALUE;
        used = 0.0D;
        exhausted = false;
        lastFlaggedOffset = 0.0D;
        ticksSinceFlagged = Integer.MAX_VALUE;
        flatStreak = 0;
        previousGlide = false;
        startUsed = 0.0D;
    }

    /** Whether {@code check} is one of the offset flags a glide tick may pass. */
    public static boolean isOffsetFlag(Check check) {
        return OFFSET_FLAGS.contains(check.getClass());
    }

    /** Marks the selected prediction of a Java movement as passed when its flags are tolerated. */
    public void apply(CultPlayer player, PredictionResult result) {
        SimulationContext context = result.getSimulationContext();
        if (context == null || result.isTeleport) return;
        boolean glideTick = context.getVehicle() == null
                && (context.usesFallFlyingMovement() && !context.getWorldData().isInLiquid()
                        || context.getRiptideLevel() > 0
                        || player.riptideSpinAttackTicks > 0);
        List<PredictionResult.Flag> flags = result.getFlags();
        boolean flagged = !result.isExempt() && result.getFlagSeverity() > 0.0D && !flags.isEmpty();
        boolean onlyOffsetFlags = flagged;
        double offset = 0.0D;
        if (flagged) {
            offset = result.getOffset();
            for (PredictionResult.Flag flag : flags) {
                if (!isOffsetFlag(flag.getCheck())) {
                    onlyOffsetFlags = false;
                    break;
                }
                offset = Math.max(offset, flag.getSeverity());
            }
        }
        // Read only on a flagged tick; the leak of the ticks between uses the settings last read.
        if (onlyOffsetFlags)
            settings = Settings.from(CultAPI.INSTANCE.getConfigManager().getConfig());
        if (tolerate(glideTick, onlyOffsetFlags, offset, settings)) result.setGlideTolerated(true);
    }
}
