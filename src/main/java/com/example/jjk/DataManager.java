package com.example.jjk;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class DataManager {

    private final JJKPlugin plugin;
    private final File file;
    private final Map<UUID, PlayerData> cache = new HashMap<>();

    public DataManager(JJKPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    public void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection players = yml.getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String id : players.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(id);
            } catch (IllegalArgumentException e) {
                continue;
            }
            ConfigurationSection s = players.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            PlayerData d = new PlayerData(uuid, s.getString("name", "unknown"));
            d.setCurrent(s.getString("current", ""));
            d.setWolvesTamed(s.getInt("wolves-tamed", 0));
            d.setNightKills(s.getInt("night-kills", 0));
            d.setJukeboxMillis(s.getLong("jukebox-millis", 0L));
            d.setGambleUnlocked(s.getBoolean("gamble-unlocked", false));
            d.setHakariFightDone(s.getBoolean("hakari-fight-done", false));
            d.setHakariDiamondsDone(s.getBoolean("hakari-diamonds-done", false));
            for (String c : PlayerData.CHARACTER_KEYS) {
                String base = "characters." + c + ".";
                d.setUnlocked(c, s.getBoolean(base + "unlocked", false));
                d.setLevel(c, s.getInt(base + "level", 1));
                d.setXp(c, s.getInt(base + "xp", 0));
                d.setOutput(c, s.getDouble(base + "output", 0.0));
            }
            for (Ability a : Ability.values()) {
                d.setVariant(a.getKey(), s.getInt("variants." + a.getKey(), 0));
            }
            cache.put(uuid, d);
        }
    }

    public PlayerData get(Player p) {
        PlayerData d = cache.computeIfAbsent(p.getUniqueId(), id -> new PlayerData(id, p.getName()));
        d.setName(p.getName());
        return d;
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (PlayerData d : cache.values()) {
            String base = "players." + d.getUuid();
            yml.set(base + ".name", d.getName());
            yml.set(base + ".current", d.getCurrent());
            yml.set(base + ".wolves-tamed", d.getWolvesTamed());
            yml.set(base + ".night-kills", d.getNightKills());
            yml.set(base + ".jukebox-millis", d.getJukeboxMillis());
            yml.set(base + ".gamble-unlocked", d.isGambleUnlocked());
            yml.set(base + ".hakari-fight-done", d.isHakariFightDone());
            yml.set(base + ".hakari-diamonds-done", d.isHakariDiamondsDone());
            for (String c : PlayerData.CHARACTER_KEYS) {
                String cbase = base + ".characters." + c;
                yml.set(cbase + ".unlocked", d.isUnlocked(c));
                yml.set(cbase + ".level", d.getLevel(c));
                yml.set(cbase + ".xp", d.getXp(c));
                yml.set(cbase + ".output", d.getOutput(c));
            }
            for (Ability a : Ability.values()) {
                yml.set(base + ".variants." + a.getKey(), d.getVariant(a.getKey()));
            }
        }
        plugin.getDataFolder().mkdirs();
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save data.yml: " + e.getMessage());
        }
    }
}