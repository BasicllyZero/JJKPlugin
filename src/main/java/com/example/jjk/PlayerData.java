package com.example.jjk;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PlayerData {

    public static final int MAX_LEVEL = 10;
    public static final int XP_STEP = 100; // XP to go from level N to N+1 is N * 100
    public static final String[] CHARACTER_KEYS = {"sukuna", "gojo", "tenshadows"};

    private final UUID uuid;
    private String name;
    private String current = "";
    private int wolvesTamed;
    private int nightKills;
    private double energy = 100.0; // runtime only, refills after a restart

    private final Map<String, Boolean> unlocked = new HashMap<>();
    private final Map<String, Integer> levels = new HashMap<>();
    private final Map<String, Integer> xp = new HashMap<>();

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

    public double getEnergy() {
        return energy;
    }

    public void setEnergy(double energy) {
        this.energy = energy;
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
        while (level < MAX_LEVEL && total >= level * XP_STEP) {
            total -= level * XP_STEP;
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