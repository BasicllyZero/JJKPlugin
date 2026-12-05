package com.example.jjk;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PlayerData {

    public static final int MAX_LEVEL = Stats.MAX_LEVEL;
    public static final String[] CHARACTER_KEYS = {"sukuna", "gojo", "tenshadows", "hakari"};

    private final UUID uuid;
    private String name;
    private String current = "";
    private int wolvesTamed;
    private int nightKills;
    private long jukeboxMillis;        // Hakari: time spent near a jukebox
    private boolean gambleUnlocked;    // Hakari: requirements done, /gamble is available
    private boolean hakariFightDone;   // Hakari: popped a totem, then won a fight in time
    private boolean hakariDiamondsDone; // Hakari: had 64 Diamonds at least once
    private double energy = 100.0;     // runtime only
    private double focus = 0.0;        // runtime only
    private long lastCombatMillis;     // runtime only: last hit or cast, Output decays after a quiet spell

    private final Map<String, Boolean> unlocked = new HashMap<>();
    private final Map<String, Integer> levels = new HashMap<>();
    private final Map<String, Integer> xp = new HashMap<>();
    private final Map<String, Double> output = new HashMap<>();
    private final Map<String, Integer> variants = new HashMap<>();

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCurrent() {
        return current;
    }

    public void setCurrent(String current) {
        this.current = current;
    }

    public int getWolvesTamed() {
        return wolvesTamed;
    }

    public void setWolvesTamed(int wolvesTamed) {
        this.wolvesTamed = wolvesTamed;
    }

    public int getNightKills() {
        return nightKills;
    }

    public void setNightKills(int nightKills) {
        this.nightKills = nightKills;
    }

    public long getJukeboxMillis() {
        return jukeboxMillis;
    }

    public void setJukeboxMillis(long jukeboxMillis) {
        this.jukeboxMillis = jukeboxMillis;
    }

    public boolean isGambleUnlocked() {
        return gambleUnlocked;
    }

    public void setGambleUnlocked(boolean gambleUnlocked) {
        this.gambleUnlocked = gambleUnlocked;
    }

    public boolean isHakariFightDone() {
        return hakariFightDone;
    }

    public void setHakariFightDone(boolean hakariFightDone) {
        this.hakariFightDone = hakariFightDone;
    }

    public boolean isHakariDiamondsDone() {
        return hakariDiamondsDone;
    }

    public void setHakariDiamondsDone(boolean hakariDiamondsDone) {
        this.hakariDiamondsDone = hakariDiamondsDone;
    }

    public double getEnergy() {
        return energy;
    }

    public void setEnergy(double energy) {
        this.energy = energy;
    }

    public double getFocus() {
        return focus;
    }

    public void setFocus(double focus) {
        this.focus = Math.max(0, Math.min(Stats.MAX_FOCUS, focus));
    }

    public long getLastCombatMillis() {
        return lastCombatMillis;
    }

    // Call whenever the player hits something or casts an ability
    public void markCombat() {
        this.lastCombatMillis = System.currentTimeMillis();
    }

    public boolean isUnlocked(String character) {
        return unlocked.getOrDefault(character, false);
    }

    public void setUnlocked(String character, boolean value) {
        unlocked.put(character, value);
    }

    public int getLevel(String character) {
        return levels.getOrDefault(character, 1);
    }

    public void setLevel(String character, int level) {
        levels.put(character, level);
    }

    public int getXp(String character) {
        return xp.getOrDefault(character, 0);
    }

    public void setXp(String character, int value) {
        xp.put(character, value);
    }

    // Output is kept per character, from 0 to 100
    public double getOutput(String character) {
        return output.getOrDefault(character, 0.0);
    }

    public void setOutput(String character, double value) {
        output.put(character, Math.max(0, Math.min(Stats.MAX_OUTPUT, value)));
    }

    // Each ability remembers which variant the player picked (0 is the default)
    public int getVariant(String abilityKey) {
        return variants.getOrDefault(abilityKey, 0);
    }

    public void setVariant(String abilityKey, int index) {
        variants.put(abilityKey, index);
    }

    // Adds XP to a character and returns how many levels were gained
    public int addXp(String character, int amount) {
        if (!isUnlocked(character)) {
            return 0;
        }
        int level = getLevel(character);
        if (level >= MAX_LEVEL) {
            return 0;
        }
        int total = getXp(character) + amount;
        int gained = 0;
        while (level < MAX_LEVEL && total >= Stats.xpToNext(level)) {
            total -= Stats.xpToNext(level);
            level++;
            gained++;
        }
        if (level >= MAX_LEVEL) {
            total = 0;
        }
        setLevel(character, level);
        setXp(character, total);
        return gained;
    }
}