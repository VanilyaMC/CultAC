package ac.cult.cultac.checks.impl.prediction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ac.cult.cultac.checks.impl.prediction.GlideTolerance.Settings;
import org.junit.jupiter.api.Test;

/** Which elytra, riptide and landing offsets GlideTolerance lets pass without a Simulation flag or a setback. */
class GlideToleranceTest {
    private static final Settings DEFAULTS = Settings.DEFAULTS;

    /** The live Elytra offsets of one flight (2026-11-15 19:13), 14 ticks fading by the glide drag. */
    private static final double[] LIVE_FLIGHT = {
        0.109617, 0.091554, 0.080240, 0.076681, 0.075061, 0.073474, 0.071920, 0.070399, 0.068908, 0.067449, 0.066020,
        0.064620, 0.063250, 0.061743
    };

    @Test
    void aLiveFlightThatWasSetBackIsTolerated() {
        GlideTolerance tolerance = new GlideTolerance();
        for (double offset : LIVE_FLIGHT) {
            assertTrue(tolerance.tolerate(true, true, offset, DEFAULTS), "offset " + offset);
        }
    }

    @Test
    void aLargeOffsetInFlightStillFlags() {
        GlideTolerance tolerance = new GlideTolerance();
        assertFalse(tolerance.tolerate(true, true, 1.490047, DEFAULTS));
        assertFalse(tolerance.tolerate(true, true, 0.619614, DEFAULTS));
        assertFalse(tolerance.tolerate(true, true, DEFAULTS.tolerance(), DEFAULTS));
    }

    /** A client that adds speed in flight keeps an offset that does not fade; the budget runs out within a second. */
    @Test
    void aSteadyBoostRunsOutOfBudgetAndFlags() {
        GlideTolerance tolerance = new GlideTolerance();
        int tolerated = 0;
        for (int tick = 0; tick < 20; tick++) {
            if (tolerance.tolerate(true, true, 0.2, DEFAULTS)) tolerated++;
        }
        // 0.2 + 0.15 a tick stays within 1.5 for 9 ticks; every tick after that flags.
        assertEquals(9, tolerated);
        assertFalse(tolerance.tolerate(true, true, 0.2, DEFAULTS));
    }

    @Test
    void theBudgetComesBackWhileTheFlightIsClean() {
        GlideTolerance tolerance = new GlideTolerance();
        while (tolerance.tolerate(true, true, 0.2, DEFAULTS)) {}
        for (int tick = 0; tick < 40; tick++) tolerance.tolerate(true, false, 0.0, DEFAULTS);
        assertTrue(tolerance.tolerate(true, true, 0.2, DEFAULTS));
    }

    @Test
    void theTicksJustAfterLandingAreTolerated() {
        GlideTolerance tolerance = new GlideTolerance();
        tolerance.tolerate(true, false, 0.0, DEFAULTS);
        for (int tick = 1; tick <= DEFAULTS.ticksAfter(); tick++) {
            assertTrue(tolerance.tolerate(false, true, 0.05, DEFAULTS), "tick " + tick + " after landing");
        }
        assertFalse(tolerance.tolerate(false, true, 0.05, DEFAULTS), "past the landing window");
    }

    @Test
    void walkingWithoutAFlightIsNotTolerated() {
        GlideTolerance tolerance = new GlideTolerance();
        assertFalse(tolerance.tolerate(false, true, 0.01, DEFAULTS));
    }

    /** NoFall, knockback or a step flag on the same tick keeps the whole tick flagged. */
    @Test
    void otherFlagsOnTheTickAreNotTolerated() {
        GlideTolerance tolerance = new GlideTolerance();
        assertFalse(tolerance.tolerate(true, false, 0.01, DEFAULTS));
    }

    @Test
    void aRespawnEndsTheFlight() {
        GlideTolerance tolerance = new GlideTolerance();
        tolerance.tolerate(true, false, 0.0, DEFAULTS);
        tolerance.reset();
        assertFalse(tolerance.tolerate(false, true, 0.05, DEFAULTS));
    }

    private static final Settings FADING = new Settings(
            DEFAULTS.tolerance(), DEFAULTS.budget(), 0.01, DEFAULTS.ticksAfter(), true);

    /** The default keeps the earlier behaviour: a steady 0.05 a tick passes for as long as the flight lasts. */
    @Test
    void byDefaultASteadyOffsetAtTheLeakPassesForever() {
        GlideTolerance tolerance = new GlideTolerance();
        for (int tick = 0; tick < 2000; tick++) {
            assertTrue(tolerance.tolerate(true, true, DEFAULTS.leak(), DEFAULTS), "tick " + tick);
        }
    }

    @Test
    void fadingOnlyFlagsASteadyOffset() {
        GlideTolerance tolerance = new GlideTolerance();
        assertTrue(tolerance.tolerate(true, true, 0.05, FADING));
        assertFalse(tolerance.tolerate(true, true, 0.05, FADING), "an offset that does not fall flags");
        assertFalse(tolerance.tolerate(true, true, 0.05, FADING));
    }

    @Test
    void fadingOnlyStillPassesTheLiveFlight() {
        GlideTolerance tolerance = new GlideTolerance();
        for (double offset : LIVE_FLIGHT) {
            assertTrue(tolerance.tolerate(true, true, offset, FADING), "offset " + offset);
        }
    }

    /** Short runs that restart at once are a steady offset in pieces: a run starts only after the budget leaked away. */
    @Test
    void fadingOnlyDoesNotAllowRunsToFollowEachOther() {
        GlideTolerance tolerance = new GlideTolerance();
        int passed = 0;
        for (int tick = 0; tick < 1000; tick++) {
            // 0.05 at the start of a run, a clean tick between: the pattern 0.025 a tick would pass without the rule.
            if (tick % 2 == 0 && tolerance.tolerate(true, true, 0.05, FADING)) passed++;
            else if (tick % 2 == 1) tolerance.tolerate(true, false, 0.0, FADING);
        }
        // 0.05 passes, then the budget needs 5 ticks at 0.01 to leak: one pass per 6 ticks at most.
        assertTrue(passed <= 1000 / 6 + 1, "passed " + passed);
    }

    @Test
    void fadingOnlyNeedsAStrictFall() {
        GlideTolerance tolerance = new GlideTolerance();
        assertTrue(tolerance.tolerate(true, true, 0.08, FADING));
        assertTrue(tolerance.tolerate(true, true, 0.07, FADING));
        assertFalse(tolerance.tolerate(true, true, 0.07, FADING), "equal is not a fall");
        assertFalse(tolerance.tolerate(true, true, 0.09, FADING), "a rise flags");
    }

    private static final Settings SLACK = new Settings(
            DEFAULTS.tolerance(), DEFAULTS.budget(), 0.01, DEFAULTS.ticksAfter(), true, 0.05);

    /** Runs one offset series through a fresh tolerance; a zero offset is a clean tick. Returns the passed offsets. */
    private static double[] run(double[] series, Settings settings) {
        GlideTolerance tolerance = new GlideTolerance();
        double[] passed = new double[series.length];
        for (int tick = 0; tick < series.length; tick++) {
            double offset = series[tick];
            boolean flagged = offset > 0.0D;
            boolean ok = tolerance.tolerate(true, flagged, offset, settings);
            passed[tick] = flagged && ok ? offset : -1.0D;
        }
        return passed;
    }

    private static int count(double[] passed, double[] series, boolean wantPassed) {
        int n = 0;
        for (int i = 0; i < series.length; i++) {
            if (series[i] > 0.0D && (passed[i] >= 0.0D) == wantPassed) n++;
        }
        return n;
    }

    /** Whatever the pattern, what passes stays within the budget plus the leak of the ticks. */
    private static void assertBounded(double[] passed, Settings settings) {
        double sum = 0.0D;
        for (double v : passed) if (v > 0.0D) sum += v;
        double allowed = settings.budget() + settings.leak() * passed.length;
        assertTrue(sum <= allowed + 1.0E-9, "passed " + sum + " of at most " + allowed);
    }

    private static double[] fade(int ticks, double start, double factor) {
        double[] out = new double[ticks];
        double v = start;
        for (int i = 0; i < ticks; i++) {
            out[i] = v;
            v *= factor;
        }
        return out;
    }

    @Test
    void aConstantOffsetFlagsAfterTheFirstTick() {
        double[] series = new double[60];
        java.util.Arrays.fill(series, 0.05);
        double[] passed = run(series, FADING);
        assertEquals(1, count(passed, series, true));
        // With the slack one tick of no fall passes (noise); a steady offset flags from the third tick on.
        double[] slackPassed = run(series, SLACK);
        assertTrue(count(slackPassed, series, true) <= 2, "passed " + count(slackPassed, series, true));
        assertBounded(slackPassed, SLACK);
        // An offset below the leak, the case that passed for ever: 0.0099 a tick for a minute.
        double[] tiny = new double[1200];
        java.util.Arrays.fill(tiny, 0.0099);
        assertTrue(count(run(tiny, SLACK), tiny, true) <= 2);
    }

    @Test
    void aRisingOffsetFlagsAfterTheFirstTick() {
        double[] series = new double[60];
        for (int i = 0; i < series.length; i++) series[i] = 0.02 + 0.001 * i;
        assertEquals(1, count(run(series, FADING), series, true));
        assertBounded(run(series, SLACK), SLACK);
    }

    @Test
    void aSawtoothIsBoundedByTheBudget() {
        double[] series = new double[200];
        for (int i = 0; i < series.length; i++) series[i] = 0.08 * Math.pow(0.9, i % 10);
        for (Settings s : new Settings[] {FADING, SLACK}) {
            double[] passed = run(series, s);
            assertBounded(passed, s);
            // Every restart is a rise: it flags (or the budget has run out already).
            assertTrue(count(passed, series, false) >= 190 / 10, "restarts flag");
        }
    }

    /** One 30% jump in a fading flight (a firework boost): the jump tick flags, the ticks after it fade again and pass. */
    @Test
    void aSingleJumpDoesNotEndTheRun() {
        double[] series = fade(60, 0.04, 0.95);
        series[30] = series[29] * 1.3;
        for (int i = 31; i < series.length; i++) series[i] = series[30] * Math.pow(0.95, i - 30);
        for (Settings s : new Settings[] {FADING, SLACK}) {
            double[] passed = run(series, s);
            assertEquals(1, count(passed, series, false), "only the jump tick flags with " + s);
            assertBounded(passed, s);
        }
    }

    /** A clean tick between flagged ticks (the engine predicted that tick) does not end the run. */
    @Test
    void cleanTicksBetweenDoNotEndTheRun() {
        double[] series = fade(60, 0.09, 0.97);
        for (int i = 0; i < series.length; i += 3) series[i] = 0.0D;
        double[] passed = run(series, FADING);
        assertEquals(0, count(passed, series, false));
    }

    /** Noise of a few percent on a fading offset: flags without the slack, passes with it. */
    @Test
    void noiseNeedsTheSlack() {
        java.util.Random random = new java.util.Random(7);
        double[] series = new double[60];
        double v = 0.03;
        for (int i = 0; i < series.length; i++) {
            series[i] = v * (1.0D + (random.nextDouble() - 0.5D) * 0.06D);
            v *= 0.96D;
        }
        assertTrue(count(run(series, FADING), series, false) > 0, "strict fading flags the noise");
        assertEquals(0, count(run(series, SLACK), series, false));
    }

    @Test
    void theSlackDefaultsToZero() {
        assertEquals(0.0D, Settings.DEFAULTS.fadingSlack());
    }

    private static final Settings FLOOR = new Settings(
            DEFAULTS.tolerance(), DEFAULTS.budget(), 0.01, DEFAULTS.ticksAfter(), true, 0.05, 0.005);

    /** The steady offset of a real glide (VanilyaTV, 2026-12-06: 0.001418 a tick for 14 seconds): flags without the floor. */
    @Test
    void aRealGlidesSteadyOffsetNeedsTheFloor() {
        double[] series = new double[600];
        java.util.Arrays.fill(series, 0.001418);
        assertTrue(count(run(series, SLACK), series, false) > 500, "without the floor it flags");
        assertEquals(0, count(run(series, FLOOR), series, false), "the floor lets it pass");
        assertBounded(run(series, FLOOR), FLOOR);
    }

    @Test
    void aSteadyOffsetAboveTheFloorStillFlags() {
        double[] series = new double[600];
        java.util.Arrays.fill(series, 0.006);
        assertTrue(count(run(series, FLOOR), series, false) > 500);
    }

    @Test
    void theFloorDefaultsToZero() {
        assertEquals(0.0D, Settings.DEFAULTS.fadingFloor());
    }

    /**
     * Hopping with the elytra on (VanilyaTV, 2026-12-06 17:14): every hop starts a glide with the same offset 0.1108.
     * Each start is a new run and passes while the budget holds; the budget still bounds the whole.
     */
    @Test
    void aGlideThatStartsAgainIsANewRun() {
        GlideTolerance tolerance = new GlideTolerance();
        int passedStarts = 0;
        double passedSum = 0.0D;
        for (int hop = 0; hop < 40; hop++) {
            boolean ok = tolerance.tolerate(true, true, 0.1108, SLACK);
            if (hop < 5) assertTrue(ok, "hop " + hop);
            if (ok) {
                passedStarts++;
                passedSum += 0.1108;
            }
            for (int tick = 0; tick < 5; tick++) tolerance.tolerate(false, false, 0.0, SLACK);
        }
        assertTrue(passedStarts < 40, "the budget runs out in the end");
        assertTrue(passedSum <= SLACK.budget() + SLACK.leak() * 240 + 1.0E-9, "passed " + passedSum);
    }

    /** A steady glide is still one run: the start exception does not reach ticks inside it. */
    @Test
    void theStartExceptionDoesNotReachTicksInsideAGlide() {
        GlideTolerance tolerance = new GlideTolerance();
        assertTrue(tolerance.tolerate(true, true, 0.08, FADING));
        assertTrue(tolerance.tolerate(true, true, 0.07, FADING));
        assertFalse(tolerance.tolerate(true, true, 0.07, FADING));
        assertFalse(tolerance.tolerate(true, true, 0.09, FADING));
    }

    private static final Settings LEAK01 = new Settings(
            DEFAULTS.tolerance(), DEFAULTS.budget(), 0.01, DEFAULTS.ticksAfter(), true, 0.05, 0.005);
    private static final Settings START = new Settings(
            DEFAULTS.tolerance(), DEFAULTS.budget(), 0.01, DEFAULTS.ticksAfter(), true, 0.05, 0.005, 0.5, 0.0125);

    /** One hop with the elytra on: a glide starts with the offset 0.11, then {@code gap - 1} ticks with no glide. */
    private static int flaggedHops(Settings settings, int hops, int period) {
        GlideTolerance tolerance = new GlideTolerance();
        int flagged = 0;
        for (int hop = 0; hop < hops; hop++) {
            if (!tolerance.tolerate(true, true, 0.11, settings)) flagged++;
            for (int tick = 1; tick < period; tick++) tolerance.tolerate(false, false, 0.0, settings);
        }
        return flagged;
    }

    /** A real hopper (9 ticks a hop): the main budget at leak 0.01 runs out, the start budget never does. */
    @Test
    void theStartBudgetCarriesARealHopperAndTheMainBudgetAloneDoesNot() {
        assertTrue(flaggedHops(LEAK01, 400, 9) > 0, "without the start budget the hopper flags");
        assertEquals(0, flaggedHops(START, 400, 9), "with it the hopper never flags");
    }

    /**
     * Starting and stopping a glide faster than a real hopper does: it passes no more than the two budgets and their
     * leaks give (the start budget adds its own leak to the ceiling), and it flags once they run out.
     */
    @Test
    void aFastStartStopIsBoundedByTheTwoBudgets() {
        int hops = 400;
        int period = 4;
        int flagged = flaggedHops(START, hops, period);
        assertTrue(flagged > 0, "starts every 4 ticks flag in the end");
        double passed = (hops - flagged) * 0.11;
        double bound = START.budget() + START.leak() * hops * period + START.startBudget() + START.startLeak() * hops * period;
        assertTrue(passed <= bound + 1.0E-9, "passed " + passed + " of at most " + bound);
    }

    /** Glide starts draw on their own budget: the main budget stays full for a client that adds speed in a glide. */
    @Test
    void theStartsDoNotSpendTheMainBudget() {
        Settings plain = new Settings(
                DEFAULTS.tolerance(), DEFAULTS.budget(), 0.01, DEFAULTS.ticksAfter(), false, 0.0, 0.0, 0.5, 0.0125);
        GlideTolerance tolerance = new GlideTolerance();
        // 20 hop starts first: they would have used 2.2 of a main budget of 1.5 if they drew on it
        for (int hop = 0; hop < 20; hop++) {
            tolerance.tolerate(true, true, 0.11, plain);
            for (int tick = 1; tick < 12; tick++) tolerance.tolerate(false, false, 0.0, plain);
        }
        int passed = 0;
        for (int tick = 0; tick < 30; tick++) {
            // one glide of 30 ticks with a steady 0.2: its first tick is a start, the rest draw on the main budget
            if (tolerance.tolerate(true, true, 0.2, plain)) passed++;
        }
        // the main budget of 1.5 (plus its leak) passes about eight ticks of 0.2, as if no start had come before
        assertTrue(passed >= 6 && passed <= 12, "passed " + passed);
    }

    @Test
    void theStartBudgetDefaultsToOff() {
        assertEquals(0.0D, Settings.DEFAULTS.startBudget());
        assertEquals(0.0D, Settings.DEFAULTS.startLeak());
    }
}
