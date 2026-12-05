package com.example.jjk;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public class CombatListener implements Listener {

    private static final double OUTPUT_PER_HIT = 1.5;
    private static final double FOCUS_PER_STILL_SECOND = 10.0;
    private static final int STILL_SECONDS_NEEDED = 3;
    private static final double FOCUS_COST_BLACK_FLASH = 25.0;
    private static final double BLACK_FLASH_MULTIPLIER = 2.5;

    private final JJKPlugin plugin;
    private final DataManager data;
    private final Random random = new Random();
    private final Map<UUID, Location> lastPos = new HashMap<>();
    private final Map<UUID, Integer> stillSeconds = new HashMap<>();

    public CombatListener(JJKPlugin plugin, DataManager data) {
        this.plugin = plugin;
        this.data = data;
    }

    // Runs once a second. Output decays after a quiet spell, and players who stand still for 3 seconds gain Focus.
    public void tick() {
        long nowMs = System.currentTimeMillis();
        long decayDelayMs = (long) (plugin.getConfig().getDouble("output.decay-delay-seconds", 10) * 1000);
        double decayPerSecond = plugin.getConfig().getDouble("output.decay-per-second", 3.0);

        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();

            PlayerData decayData = data.get(p);
            String charKey = decayData.getCurrent();
            if (!charKey.isEmpty() && decayData.getOutput(charKey) > 0
                    && nowMs - decayData.getLastCombatMillis() >= decayDelayMs) {
                decayData.setOutput(charKey, decayData.getOutput(charKey) - decayPerSecond);
            }

            Location now = p.getLocation();
            Location before = lastPos.get(id);
            boolean still = before != null
                    && before.getWorld() != null
                    && before.getWorld().equals(now.getWorld())
                    && before.distanceSquared(now) < 0.0025;
            lastPos.put(id, now);

            if (!still) {
                stillSeconds.put(id, 0);
                continue;
            }
            int secs = stillSeconds.getOrDefault(id, 0) + 1;
            stillSeconds.put(id, secs);
            if (secs < STILL_SECONDS_NEEDED) {
                continue;
            }
            PlayerData pd = data.get(p);
            if (pd.getCurrent().isEmpty()) {
                continue;
            }
            pd.setFocus(pd.getFocus() + FOCUS_PER_STILL_SECOND);
        }
    }

    // Any hit a player lands charges Output (melee and abilities).
    // Black Flash and Jackpot Rush only apply to melee hits.
    @EventHandler
    public void onHit(EntityDamageByEntityEvent event) {
        Player attacker = attackerOf(event);
        if (attacker == null || !(event.getEntity() instanceof LivingEntity)) {
            return;
        }
        if (event.getEntity().equals(attacker)) {
            return;
        }
        // Hitting our own Mahoraga does not charge Output
        if (isOwnMahoraga(event.getEntity())) {
            return;
        }
        PlayerData pd = data.get(attacker);
        String key = pd.getCurrent();
        if (key.isEmpty() || !pd.isUnlocked(key)) {
            return;
        }

        boolean melee = event.getDamager() instanceof Player && !AbilityEffects.isAbilityHit();
        if (melee) {
            double chance = Stats.blackFlashChance(pd.getOutput(key), pd.getFocus());
            if (chance > 0 && random.nextDouble() < chance) {
                event.setDamage(event.getDamage() * BLACK_FLASH_MULTIPLIER);
                pd.setFocus(pd.getFocus() - FOCUS_COST_BLACK_FLASH);

                LivingEntity victim = (LivingEntity) event.getEntity();
                Location at = victim.getLocation().add(0, 1, 0);
                at.getWorld().spawnParticle(Particle.EXPLOSION_NORMAL, at, 40, 0.5, 0.5, 0.5, 0.1);
                // Heavy slowness for about a second, which works as a short stun
                victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 20, 9));
                attacker.sendMessage(ChatColor.DARK_RED + "BLACK FLASH!");
            }

            if (AbilityEffects.isRushing(attacker.getUniqueId())) {
                event.setDamage(event.getDamage() * AbilityEffects.jackpotRoll(attacker));
            }
        }

        pd.setOutput(key, pd.getOutput(key) + OUTPUT_PER_HIT);
        pd.markCombat();
    }

    private boolean isOwnMahoraga(Entity e) {
        return e instanceof IronGolem && "Mahoraga".equals(e.getCustomName());
    }

    // Melee hits and projectiles both count as the player's attack
    private Player attackerOf(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player) {
            return (Player) damager;
        }
        if (damager instanceof org.bukkit.entity.Projectile) {
            Object shooter = ((org.bukkit.entity.Projectile) damager).getShooter();
            if (shooter instanceof Player) {
                return (Player) shooter;
            }
        }
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        lastPos.remove(id);
        stillSeconds.remove(id);
        AbilityEffects.clearRush(id);
    }
}