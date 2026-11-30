package com.example.jjk;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public class UnlockListener implements Listener {

    private final JJKPlugin plugin;
    private final DataManager data;
    private final Random random = new Random();

    private final Map<UUID, Long> totemPops = new HashMap<>();
    private final Map<UUID, Long> fightEnds = new HashMap<>();
    private final Set<UUID> fightPending = new HashSet<>();

    public UnlockListener(JJKPlugin plugin, DataManager data) {
        this.plugin = plugin;
        this.data = data;
    }

    private int cfgInt(String path, int def) {
        return plugin.getConfig().getInt(path, def);
    }

    private double cfgDouble(String path, double def) {
        return plugin.getConfig().getDouble(path, def);
    }

    private static boolean isNight(World w) {
        long t = w.getTime();
        return t >= 13000 && t < 23000;
    }

    // Mobs: XP and the Sukuna Finger drop
    @EventHandler
    public void onMobDeath(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead instanceof Monster)) {
            return;
        }
        Player killer = dead.getKiller();
        if (killer == null) {
            return;
        }
        if (random.nextDouble() < cfgDouble("unlocks.sukuna-finger-drop-chance", 0.10)) {
            event.getDrops().add(plugin.getItemManager().createFinger());
        }
        plugin.grantXp(killer, cfgInt("xp.mob-kill", 10));
    }

    // Players: XP, night kills, Ten Shadows check, Gojo totem check
    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        fightPending.remove(victim.getUniqueId());
        fightEnds.remove(victim.getUniqueId());

        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) {
            return;
        }
        PlayerData kd = data.get(killer);
        plugin.grantXp(killer, cfgInt("xp.player-kill", 50));

        if (isNight(victim.getWorld())) {
            kd.setNightKills(kd.getNightKills() + 1);
            checkTenShadows(killer, kd);
        }

        Long pop = totemPops.remove(killer.getUniqueId());
        if (pop != null) {
            long windowMs = cfgInt("unlocks.gojo-totem-window-seconds", 60) * 1000L;
            boolean inTime = System.currentTimeMillis() - pop <= windowMs;
            if (inTime && random.nextDouble() < cfgDouble("unlocks.gojo-unlock-chance", 0.05)) {
                unlock(killer, kd, "gojo");
            }
        }
    }

    // Totem of Undying used by a player
    @EventHandler
    public void onTotem(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        totemPops.put(event.getEntity().getUniqueId(), System.currentTimeMillis());
    }

    // Wolves tamed by a player count toward Ten Shadows
    @EventHandler
    public void onTame(EntityTameEvent event) {
        if (!(event.getEntity() instanceof Wolf)) {
            return;
        }
        if (!(event.getOwner() instanceof Player)) {
            return;
        }
        Player owner = (Player) event.getOwner();
        PlayerData pd = data.get(owner);
        pd.setWolvesTamed(pd.getWolvesTamed() + 1);
        owner.sendMessage(ChatColor.GRAY + "Wolves tamed: " + pd.getWolvesTamed());
        checkTenShadows(owner, pd);
    }

    // Damage between players starts a fight. Surviving it gives bonus XP.
    @EventHandler
    public void onPvpDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || !(event.getDamager() instanceof Player)) {
            return;
        }
        Player victim = (Player) event.getEntity();
        Player attacker = (Player) event.getDamager();
        if (victim.equals(attacker)) {
            return;
        }
        long end = System.currentTimeMillis() + cfgInt("xp.fight-window-seconds", 30) * 1000L;
        fightEnds.put(victim.getUniqueId(), end);
        fightEnds.put(attacker.getUniqueId(), end);
        fightPending.add(victim.getUniqueId());
        fightPending.add(attacker.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        fightPending.remove(id);
        fightEnds.remove(id);
        totemPops.remove(id);
    }

    // Runs every second. Pays out the survival XP once a fight has been quiet for the window.
    public void tick() {
        long now = System.currentTimeMillis();
        Iterator<UUID> it = fightPending.iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            if (now < fightEnds.getOrDefault(id, 0L)) {
                continue;
            }
            it.remove();
            fightEnds.remove(id);
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getHealth() > 0) {
                plugin.grantXp(p, cfgInt("xp.survive-fight", 25));
            }
        }
    }

    private void checkTenShadows(Player p, PlayerData pd) {
        if (pd.isUnlocked("tenshadows")) {
            return;
        }
        int wolvesNeeded = cfgInt("unlocks.tenshadows-wolves-needed", 2);
        int killsNeeded = cfgInt("unlocks.tenshadows-night-kills-needed", 5);
        if (pd.getWolvesTamed() >= wolvesNeeded && pd.getNightKills() >= killsNeeded) {
            unlock(p, pd, "tenshadows");
        }
    }

    private void unlock(Player p, PlayerData pd, String key) {
        if (pd.isUnlocked(key)) {
            return;
        }
        pd.setUnlocked(key, true);
        p.sendMessage(ChatColor.GOLD + "You unlocked " + ChatColor.AQUA + ItemManager.characterName(key)
                + ChatColor.GOLD + "! Use /jjk pick " + key + " to equip it.");
    }
}