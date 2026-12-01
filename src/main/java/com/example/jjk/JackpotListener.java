package com.example.jjk;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public class JackpotListener implements Listener {

    private static final int JUKEBOX_RADIUS = 3;

    private final JJKPlugin plugin;
    private final DataManager data;
    private final Random random = new Random();
    private final Map<UUID, Progress> progress = new HashMap<>();

    // In-memory steps for Hakari. Jukebox time and the /gamble unlock are saved in PlayerData.
    private static class Progress {
        boolean fightDone;     // popped a totem, then won a fight inside the window
        boolean diamondsDone;  // had enough Diamonds at least once
        long popAt;            // when the last totem was popped (0 = no open fight window)
    }

    public JackpotListener(JJKPlugin plugin, DataManager data) {
        this.plugin = plugin;
        this.data = data;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private Progress progress(UUID id) {
        return progress.computeIfAbsent(id, k -> new Progress());
    }

    private int cfgInt(String path, int def) {
        return plugin.getConfig().getInt(path, def);
    }

    private double cfgDouble(String path, double def) {
        return plugin.getConfig().getDouble(path, def);
    }

    private long fightWindowMs() {
        return (long) (cfgDouble("hakari.totem-fight-seconds", 77.7) * 1000L);
    }

    private long jukeboxMs() {
        return (long) (cfgDouble("hakari.jukebox-seconds", 251) * 1000L);
    }

    // ---------- Step 1 and 2: totem, then win the fight ----------

    @EventHandler
    public void onTotem(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player p = (Player) event.getEntity();
        Progress pr = progress(p.getUniqueId());
        if (pr.fightDone) {
            return;
        }
        pr.popAt = System.currentTimeMillis();
        p.sendMessage(ChatColor.GOLD + "Totem popped. Win the fight within "
                + (int) cfgDouble("hakari.totem-fight-seconds", 77.7) + " seconds for Hakari progress.");
    }

    @EventHandler
    public void onKill(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) {
            return;
        }
        Progress pr = progress(killer.getUniqueId());
        if (pr.fightDone || pr.popAt == 0) {
            return;
        }
        if (System.currentTimeMillis() - pr.popAt <= fightWindowMs()) {
            pr.fightDone = true;
            pr.popAt = 0;
            killer.sendMessage(ChatColor.GOLD + "Fight won. Hakari progress: fight done.");
        }
    }

    // ---------- Steps 3 and 4 and the final check (runs every second) ----------

    public void tick() {
        int diamondsNeeded = cfgInt("hakari.diamonds-cost", 64);
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData pd = data.get(p);
            if (pd.isGambleUnlocked()) {
                continue;
            }
            Progress pr = progress(p.getUniqueId());

            if (nearJukebox(p)) {
                pd.setJukeboxMillis(pd.getJukeboxMillis() + 1000L);
            }

            if (!pr.diamondsDone && countDiamonds(p) >= diamondsNeeded) {
                pr.diamondsDone = true;
                p.sendMessage(ChatColor.AQUA + "You have enough Diamonds for Hakari's gamble.");
            }

            if (pr.fightDone && pr.diamondsDone && pd.getJukeboxMillis() >= jukeboxMs()) {
                pd.setGambleUnlocked(true);
                p.sendMessage(ChatColor.GOLD + "All Hakari requirements are done. Use /gamble to try for Hakari.");
            }
        }
    }

    // True if a jukebox is within a few blocks of the player
    private boolean nearJukebox(Player p) {
        Location c = p.getLocation();
        if (c.getWorld() == null) {
            return false;
        }
        int cx = c.getBlockX();
        int cy = c.getBlockY();
        int cz = c.getBlockZ();
        for (int dx = -JUKEBOX_RADIUS; dx <= JUKEBOX_RADIUS; dx++) {
            for (int dy = -JUKEBOX_RADIUS; dy <= JUKEBOX_RADIUS; dy++) {
                for (int dz = -JUKEBOX_RADIUS; dz <= JUKEBOX_RADIUS; dz++) {
                    Block b = c.getWorld().getBlockAt(cx + dx, cy + dy, cz + dz);
                    if (b.getType() == Material.JUKEBOX) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---------- Diamonds ----------

    private int countDiamonds(Player p) {
        int total = 0;
        for (ItemStack s : p.getInventory().getContents()) {
            if (s != null && s.getType() == Material.DIAMOND) {
                total += s.getAmount();
            }
        }
        return total;
    }

    // Removes exactly the given amount of Diamonds. Returns false if the player doesn't have enough.
    private boolean takeDiamonds(Player p, int amount) {
        if (countDiamonds(p) < amount) {
            return false;
        }
        PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getContents();
        int remaining = amount;
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack s = contents[i];
            if (s == null || s.getType() != Material.DIAMOND) {
                continue;
            }
            int take = Math.min(remaining, s.getAmount());
            remaining -= take;
            if (take == s.getAmount()) {
                contents[i] = null;
            } else {
                s.setAmount(s.getAmount() - take);
            }
        }
        inv.setContents(contents);
        return true;
    }

    // ---------- /gamble ----------

    // Called by the /gamble command. Costs 64 Diamonds and has a 20% chance to unlock Hakari.
    public void gamble(Player p) {
        PlayerData pd = data.get(p);
        if (!pd.isGambleUnlocked()) {
            p.sendMessage(ChatColor.RED + "/gamble is locked. Finish the Hakari requirements first.");
            return;
        }
        if (pd.isUnlocked("hakari")) {
            p.sendMessage(ChatColor.GRAY + "You already have Hakari: Jackpot.");
            return;
        }
        int cost = cfgInt("hakari.diamonds-cost", 64);
        if (!takeDiamonds(p, cost)) {
            p.sendMessage(ChatColor.RED + "You need " + cost + " Diamonds to gamble.");
            return;
        }
        p.sendMessage(ChatColor.GRAY + "You put " + cost + " Diamonds on the table...");
        if (random.nextDouble() < cfgDouble("hakari.gamble-chance", 0.20)) {
            pd.setUnlocked("hakari", true);
            p.sendMessage(ChatColor.GOLD + "JACKPOT! You unlocked " + ItemManager.characterName("hakari") + ".");
        } else {
            p.sendMessage(ChatColor.RED + "No luck this time. The Diamonds are gone.");
        }
    }
}