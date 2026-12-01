package com.example.jjk;

// All balance formulas live here so they can be tuned in one place.
public final class Stats {

    public static final int MAX_LEVEL = 100;
    public static final double MAX_OUTPUT = 100.0;
    public static final double MAX_FOCUS = 100.0;
    public static final double BASE_CE = 100.0;
    public static final double CE_AT_MAX_LEVEL = 500.0;

    private Stats() {
    }

    // 0.0 at level 1, 1.0 at level 100
    private static double progress(int level) {
        int clamped = Math.max(1, Math.min(MAX_LEVEL, level));
        return (clamped - 1) / (double) (MAX_LEVEL - 1);
    }

    // Ability damage: 1.0x at level 1, 3.0x at level 100
    public static double damageMultiplier(int level) {
        return 1.0 + 2.0 * progress(level);
    }

    // Cooldowns: up to 40% shorter at level 100
    public static double cooldownMultiplier(int level) {
        return 1.0 - 0.40 * progress(level);
    }

    // CE costs: up to 30% cheaper at level 100
    public static double costMultiplier(int level) {
        return 1.0 - 0.30 * progress(level);
    }

    // Max CE: 100 at level 1, 500 at level 100
    public static double maxEnergy(int level) {
        return BASE_CE + (CE_AT_MAX_LEVEL - BASE_CE) * progress(level);
    }

    // XP needed to go from this level to the next
    public static int xpToNext(int level) {
        return 80 + (level - 1) * 20;
    }

    // Black Flash: 0% unless Output and Focus are both above 50, then up to 10%
    public static double blackFlashChance(double output, double focus) {
        if (output < 50 || focus < 50) {
            return 0.0;
        }
        double o = (output - 50) / 50.0;
        double f = (focus - 50) / 50.0;
        return 0.10 * o * f;
    }

    // Focus shortens cooldowns: 0% at no Focus, up to 50% at full Focus
    public static double focusCooldownReduction(double focus) {
        return 0.5 * Math.min(focus, MAX_FOCUS) / MAX_FOCUS;
    }

    // Full Output unlocks Awakening
    public static boolean isAwakened(double output) {
        return output >= MAX_OUTPUT;
    }
}