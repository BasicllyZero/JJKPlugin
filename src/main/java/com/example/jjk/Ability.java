package com.example.jjk;

import java.util.ArrayList;
import java.util.List;

public enum Ability {
    // Sukuna: Shrine
    DISMANTLE("dismantle", "Dismantle", "sukuna", 1, false, 20, 4.0, 8.0, "Line", "Wide"),
    CLEAVE("cleave", "Cleave", "sukuna", 5, false, 10, 2.0, 5.0, "Quick", "Sweep"),
    MALEVOLENT_SHRINE("shrine", "Malevolent Shrine", "sukuna", 10, false, 40, 12.0, 6.0, "Domain", "Pulse"),
    WORLD_CUTTING_SLASH("wcs", "World Cutting Slash", "sukuna", 60, true, 120, 25.0, 30.0),

    // Gojo: Limitless
    BLUE("blue", "Blue", "gojo", 1, false, 30, 5.0, 10.0, "Pull", "Orb"),
    RED("red", "Red", "gojo", 5, false, 35, 6.0, 16.0, "Bullet", "Blast"),
    INFINITY("infinity", "Infinity", "gojo", 10, false, 25, 6.0, 4.0, "Repel", "Slow"),
    HOLLOW_PURPLE("purple", "Hollow Purple", "gojo", 40, true, 120, 25.0, 40.0),

    // Megumi: Ten Shadows
    DIVINE_DOGS("dogs", "Divine Dogs", "tenshadows", 1, false, 15, 5.0, 4.0, "Pack", "Hunt"),
    NUE("nue", "Nue", "tenshadows", 5, false, 20, 4.0, 7.0, "Strike", "Storm"),
    TOAD("toad", "Toad", "tenshadows", 10, false, 15, 5.0, 6.0, "Leap", "Slam"),
    MAHORAGA("mahoraga", "Mahoraga", "tenshadows", 50, true, 150, 30.0, 12.0),

    // Hakari: Jackpot
    SLOT_STRIKE("slots", "Slot Strike", "hakari", 1, false, 15, 4.0, 6.0, "Triple", "Burst"),
    LUCKY_SEVEN("seven", "Lucky Seven", "hakari", 5, false, 30, 8.0, 9.0, "Spread", "Pierce"),
    JACKPOT_DOMAIN("domain", "Jackpot Domain", "hakari", 10, false, 45, 14.0, 5.0, "Spin", "Lock"),
    JACKPOT_RUSH("rush", "Jackpot Rush", "hakari", 50, true, 110, 30.0, 10.0);

    private final String key;
    private final String displayName;
    private final String character;
    private final int unlockLevel;
    private final boolean awakening;
    private final double baseCost;
    private final double baseCooldown;
    private final double baseDamage;
    private final String[] variants;

    Ability(String key, String displayName, String character, int unlockLevel, boolean awakening,
            double baseCost, double baseCooldown, double baseDamage, String... variants) {
        this.key = key;
        this.displayName = displayName;
        this.character = character;
        this.unlockLevel = unlockLevel;
        this.awakening = awakening;
        this.baseCost = baseCost;
        this.baseCooldown = baseCooldown;
        this.baseDamage = baseDamage;
        this.variants = variants;
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getCharacter() {
        return character;
    }

    public int getUnlockLevel() {
        return unlockLevel;
    }

    // Awakening moves need full Output as well as the level
    public boolean requiresAwakening() {
        return awakening;
    }

    public double getBaseCost() {
        return baseCost;
    }

    public double getBaseCooldown() {
        return baseCooldown;
    }

    public double getBaseDamage() {
        return baseDamage;
    }

    public int variantCount() {
        return Math.max(1, variants.length);
    }

    public String variantName(int index) {
        if (variants.length == 0) {
            return "";
        }
        return variants[Math.floorMod(index, variants.length)];
    }

    // Abilities that need a target in front of the player
    public boolean needsTarget() {
        return this == DIVINE_DOGS || this == NUE;
    }

    // Abilities for one character, in declared order
    public static List<Ability> forCharacter(String character) {
        List<Ability> list = new ArrayList<>();
        for (Ability a : values()) {
            if (a.character.equals(character)) {
                list.add(a);
            }
        }
        return list;
    }
}