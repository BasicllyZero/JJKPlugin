package com.example.jjk;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// Keeps player data in two files in the plugin folder:
//   data.yml   the normal data file
//   savedata   a copy of the important data, rewritten every time data.yml is saved
// To carry data across an update, download "savedata" before replacing the plugin, then upload it
// again named "-savedata". The leading "-" marks it as an import. It is merged into the current
// data and then renamed to "-savedata.imported".
public class DataManager {

    public static final String SAVE_NAME = "savedata";
    public static final String IMPORT_NAME = "-savedata";
    private static final int SAVE_FORMAT = 1;

    private final JJKPlugin plugin;
    private final File file;
    private final File saveFile;
    private final File importFile;
    private final Map<UUID, PlayerData> cache = new HashMap<>();
    private long lastImportStamp = -1L;

    public DataManager(JJKPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
        this.saveFile = new File(plugin.getDataFolder(), SAVE_NAME);
        this.importFile = new File(plugin.getDataFolder(), IMPORT_NAME);
    }

    // ---------- Loading ----------

    public void load() {
        plugin.getDataFolder().mkdirs();
        copyQuietly(file, new File(plugin.getDataFolder(), "data.yml.bak"));
        copyQuietly(saveFile, new File(plugin.getDataFolder(), "savedata.bak"));

        // 1. The normal data file
        YamlConfiguration yml = readYaml(file);
        if (yml == null && file.exists()) {
            // Unreadable: keep it for inspection and carry on, so savedata can fill the gap
            File corrupt = new File(plugin.getDataFolder(), "data.yml.corrupt-" + System.currentTimeMillis());
            if (file.renameTo(corrupt)) {
                plugin.getLogger().severe("data.yml could not be read. It was moved to " + corrupt.getName() + ".");
            }
        }
        if (yml != null) {
            ConfigurationSection players = yml.getConfigurationSection("players");
            if (players != null) {
                for (String id : players.getKeys(false)) {
                    UUID uuid = parseUuid(id);
                    ConfigurationSection s = players.getConfigurationSection(id);
                    if (uuid != null && s != null) {
                        cache.put(uuid, readPlayer(uuid, s));
                    }
                }
            }
        }

        // 2. Anyone who is in savedata but missing from data.yml is restored from it
        int restored = 0;
        YamlConfiguration backup = readYaml(saveFile);
        if (backup != null) {
            ConfigurationSection players = backup.getConfigurationSection("players");
            if (players != null) {
                for (String id : players.getKeys(false)) {
                    UUID uuid = parseUuid(id);
                    ConfigurationSection s = players.getConfigurationSection(id);
                    if (uuid != null && s != null && !cache.containsKey(uuid)) {
                        cache.put(uuid, readPlayer(uuid, s));
                        restored++;
                    }
                }
            }
        }
        if (restored > 0) {
            plugin.getLogger().info("Restored " + restored + " player(s) from savedata that were missing from data.yml.");
        }

        // 3. Writes both files, which also creates savedata if it did not exist
        save();

        // 4. An uploaded -savedata is imported right away
        checkImport();
    }

    private static UUID parseUuid(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // Returns null if the file does not exist or cannot be read
    private YamlConfiguration readYaml(File f) {
        if (!f.exists()) {
            return null;
        }
        YamlConfiguration yml = new YamlConfiguration();
        try {
            yml.load(f);
            return yml;
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("Could not read " + f.getName() + ": " + e.getMessage());
            return null;
        }
    }

    // ---------- Reading and writing one player ----------

    private PlayerData readPlayer(UUID uuid, ConfigurationSection s) {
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
            d.setLevel(c, clampLevel(s.getInt(base + "level", 1)));
            d.setXp(c, s.getInt(base + "xp", 0));
            d.setOutput(c, s.getDouble(base + "output", 0.0));
        }
        for (Ability a : Ability.values()) {
            d.setVariant(a.getKey(), s.getInt("variants." + a.getKey(), 0));
        }
        return d;
    }

    private void writePlayer(YamlConfiguration yml, PlayerData d) {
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

    private static int clampLevel(int level) {
        return Math.max(1, Math.min(PlayerData.MAX_LEVEL, level));
    }

    // Merges one backed-up player into existing data. Only values the backup actually has are used,
    // so characters or fields added after the backup was made keep what they already have.
    // Unlocks and counters can only go up, so an older backup never takes something away.
    private void mergePlayer(PlayerData d, ConfigurationSection s) {
        if (s.contains("name")) {
            d.setName(s.getString("name", d.getName()));
        }
        String current = s.getString("current", "");
        if (!current.isEmpty()) {
            d.setCurrent(current);
        }
        if (s.contains("wolves-tamed")) {
            d.setWolvesTamed(Math.max(d.getWolvesTamed(), s.getInt("wolves-tamed")));
        }
        if (s.contains("night-kills")) {
            d.setNightKills(Math.max(d.getNightKills(), s.getInt("night-kills")));
        }
        if (s.contains("jukebox-millis")) {
            d.setJukeboxMillis(Math.max(d.getJukeboxMillis(), s.getLong("jukebox-millis")));
        }
        if (s.contains("gamble-unlocked")) {
            d.setGambleUnlocked(d.isGambleUnlocked() || s.getBoolean("gamble-unlocked"));
        }
        if (s.contains("hakari-fight-done")) {
            d.setHakariFightDone(d.isHakariFightDone() || s.getBoolean("hakari-fight-done"));
        }
        if (s.contains("hakari-diamonds-done")) {
            d.setHakariDiamondsDone(d.isHakariDiamondsDone() || s.getBoolean("hakari-diamonds-done"));
        }
        for (String c : PlayerData.CHARACTER_KEYS) {
            String base = "characters." + c + ".";
            if (s.contains(base + "unlocked")) {
                d.setUnlocked(c, d.isUnlocked(c) || s.getBoolean(base + "unlocked"));
            }
            if (s.contains(base + "level")) {
                d.setLevel(c, clampLevel(s.getInt(base + "level")));
            }
            if (s.contains(base + "xp")) {
                d.setXp(c, s.getInt(base + "xp"));
            }
            if (s.contains(base + "output")) {
                d.setOutput(c, s.getDouble(base + "output"));
            }
        }
        for (Ability a : Ability.values()) {
            String path = "variants." + a.getKey();
            if (s.contains(path)) {
                d.setVariant(a.getKey(), s.getInt(path));
            }
        }
    }

    // ---------- Access ----------

    public PlayerData get(Player p) {
        PlayerData d = cache.computeIfAbsent(p.getUniqueId(), id -> new PlayerData(id, p.getName()));
        d.setName(p.getName());
        return d;
    }

    // ---------- Saving ----------

    // Writes data.yml, then savedata, so savedata always matches the normal data file
    public void save() {
        plugin.getDataFolder().mkdirs();
        if (cache.isEmpty() && (file.exists() || saveFile.exists())) {
            // Nothing loaded but files exist: never overwrite them with an empty file
            return;
        }

        YamlConfiguration data = new YamlConfiguration();
        for (PlayerData d : cache.values()) {
            writePlayer(data, d);
        }
        if (!writeAtomic(data, file)) {
            plugin.getLogger().severe("Could not save data.yml.");
        }

        YamlConfiguration save = new YamlConfiguration();
        save.options().header("JJKPlugin savedata. Download this before updating the plugin.\n"
                + "To restore it, upload it to this folder named -savedata (with the leading dash).");
        save.set("format", SAVE_FORMAT);
        save.set("plugin-version", plugin.getDescription().getVersion());
        save.set("saved-at", System.currentTimeMillis());
        for (PlayerData d : cache.values()) {
            writePlayer(save, d);
        }
        if (!writeAtomic(save, saveFile)) {
            plugin.getLogger().severe("Could not save savedata.");
        }
    }

    // Writes to a temporary file first, then moves it over the real one, so a crash
    // in the middle of a save can't leave a half-written file.
    private boolean writeAtomic(YamlConfiguration yml, File target) {
        File tmp = new File(target.getPath() + ".tmp");
        try {
            yml.save(tmp);
            try {
                Files.move(tmp.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Write failed for " + target.getName() + ": " + e.getMessage());
            return false;
        }
    }

    private void copyQuietly(File from, File to) {
        if (!from.exists() || from.length() == 0) {
            return;
        }
        try {
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not copy " + from.getName() + " to " + to.getName() + ": " + e.getMessage());
        }
    }

    // ---------- Importing -savedata ----------

    // If a file named -savedata is in the plugin folder, merges it into the current data.
    // Returns a message for the admin, or null if there is nothing to import.
    public String checkImport() {
        if (!importFile.exists()) {
            return null;
        }
        long stamp = importFile.lastModified() + importFile.length();
        if (stamp == lastImportStamp) {
            return null; // already handled, and the file could not be renamed
        }
        lastImportStamp = stamp;

        YamlConfiguration yml = readYaml(importFile);
        if (yml == null) {
            moveAside(importFile, new File(plugin.getDataFolder(), IMPORT_NAME + ".failed"));
            String msg = "Import failed: -savedata could not be read. Nothing was changed. "
                    + "The file was renamed to -savedata.failed.";
            plugin.getLogger().severe(msg);
            return msg;
        }

        // Safety copies of the current files, in case the import is not what was wanted
        copyQuietly(file, new File(plugin.getDataFolder(), "data.yml.before-import"));
        copyQuietly(saveFile, new File(plugin.getDataFolder(), "savedata.before-import"));

        int merged = 0;
        int added = 0;
        ConfigurationSection players = yml.getConfigurationSection("players");
        if (players != null) {
            for (String id : players.getKeys(false)) {
                UUID uuid = parseUuid(id);
                ConfigurationSection s = players.getConfigurationSection(id);
                if (uuid == null || s == null) {
                    continue;
                }
                PlayerData d = cache.get(uuid);
                if (d == null) {
                    d = new PlayerData(uuid, s.getString("name", "unknown"));
                    cache.put(uuid, d);
                    added++;
                }
                mergePlayer(d, s);
                merged++;
            }
        }

        moveAside(importFile, new File(plugin.getDataFolder(), IMPORT_NAME + ".imported"));
        save();

        String msg = "Imported -savedata: " + merged + " player(s) merged (" + added + " new). "
                + "Saved to data.yml and savedata. The file was renamed to -savedata.imported.";
        plugin.getLogger().info(msg);
        return msg;
    }

    private void moveAside(File from, File to) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not rename " + from.getName() + ": " + e.getMessage());
        }
    }
}
