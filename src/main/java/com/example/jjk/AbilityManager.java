package com.example.jjk;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Wolf;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class AbilityManager {

    // Level needed for ability 1, 2 and 3 of a character
    private static final int[] UNLOCK_LEVELS = {1, 5, 10};
    private static final double TARGET_RANGE = 20.0;

    private final JJKPlugin plugin;
    private final DataManager data;
    private final Map<String, Long> cooldownUntil = new HashMap<>();
    private final Map<UUID, Integer> selected = new HashMap<>();
    private final Map<UUID, Long> lastAbility = new HashMap<>();

    public AbilityManager(JJKPlugin plugin, DataManager data) {
        this.plugin = plugin;
        this.data = data;
    }

    // ---------- Selection ----------

    public List<Ability> available(PlayerData pd) {
        List<Ability> out = new ArrayList<>();
        String current = pd.getCurrent();
        if (current.isEmpty()) {
            return out;
        }
        List<Ability> all = Ability.forCharacter(current);
        int level = pd.getLevel(current);
        for (int i = 0; i < all.size() && i < UNLOCK_LEVELS.length; i++) {
            if (level >= UNLOCK_LEVELS[i]) {
                out.add(all.get(i));
            }
        }
        return out;
    }

    public void resetSelection(Player p) {
        selected.remove(p.getUniqueId());
    }

    private int index(Player p, List<Ability> list) {
        return selected.getOrDefault(p.getUniqueId(), 0) % list.size();
    }

    public void cycle(Player p) {
        PlayerData pd = data.get(p);
        if (pd.getCurrent().isEmpty()) {
            p.sendMessage(ChatColor.RED + "Pick a character first with /jjk pick.");
            return;
        }
        List<Ability> avail = available(pd);
        if (avail.size() < 2) {
            p.sendMessage(ChatColor.GRAY + "You only have one ability unlocked right now.");
            return;
        }
        int next = (index(p, avail) + 1) % avail.size();
        selected.put(p.getUniqueId(), next);
        p.sendMessage(ChatColor.AQUA + "Ability: " + avail.get(next).getDisplayName());
    }

    // ---------- Energy and cooldowns ----------

    private int maxEnergy(PlayerData pd) {
        int base = plugin.getConfig().getInt("energy.base-max", 100);
        int perLevel = plugin.getConfig().getInt("energy.per-level-bonus", 5);
        int level = pd.getCurrent().isEmpty() ? 1 : pd.getLevel(pd.getCurrent());
        return base + perLevel * (level - 1);
    }

    // 100% energy gives half the cooldown, 50% gives the base, 0% gives double
    static double cooldownFactor(double percent) {
        if (percent >= 50) {
            return 1.0 - (percent - 50) / 100.0;
        }
        return 1.0 + (50 - percent) / 50.0;
    }

    private double cooldownLeft(Player p, Ability a) {
        long ready = cooldownUntil.getOrDefault(key(p, a), 0L);
        return Math.max(0, ready - System.currentTimeMillis()) / 1000.0;
    }

    private String key(Player p, Ability a) {
        return p.getUniqueId() + ":" + a.name();
    }

    private int cost(Ability a) {
        return plugin.getConfig().getInt("abilities." + a.getKey() + ".cost", 20);
    }

    private double baseCooldown(Ability a) {
        return plugin.getConfig().getDouble("abilities." + a.getKey() + ".cooldown", 5.0);
    }

    // ---------- Casting ----------

    public void cast(Player p) {
        PlayerData pd = data.get(p);
        if (pd.getCurrent().isEmpty()) {
            p.sendMessage(ChatColor.RED + "Pick a character first with /jjk pick.");
            return;
        }
        List<Ability> avail = available(pd);
        if (avail.isEmpty()) {
            p.sendMessage(ChatColor.RED + "No abilities unlocked.");
            return;
        }
        Ability a = avail.get(index(p, avail));
        long now = System.currentTimeMillis();

        long ready = cooldownUntil.getOrDefault(key(p, a), 0L);
        if (now < ready) {
            p.sendMessage(ChatColor.RED + a.getDisplayName() + " is on cooldown ("
                    + String.format("%.1f", (ready - now) / 1000.0) + "s).");
            return;
        }

        int cost = cost(a);
        if (pd.getEnergy() < cost) {
            p.sendMessage(ChatColor.RED + "Not enough cursed energy (needs " + cost + ").");
            return;
        }

        LivingEntity target = null;
        if (a.needsTarget()) {
            target = findTarget(p, TARGET_RANGE);
            if (target == null) {
                p.sendMessage(ChatColor.RED + "No target in front of you.");
                return;
            }
        }

        // Cooldown depends on energy at the moment of the cast
        double percent = pd.getEnergy() * 100.0 / maxEnergy(pd);
        long cdMs = (long) (baseCooldown(a) * cooldownFactor(percent) * 1000);

        pd.setEnergy(pd.getEnergy() - cost);
        cooldownUntil.put(key(p, a), now + cdMs);
        lastAbility.put(p.getUniqueId(), now);

        execute(a, p, target);
        plugin.grantXp(p, plugin.getConfig().getInt("xp.ability-use", 5));
    }

    // Regen and action bar, runs every 10 ticks (0.5 seconds)
    public void tick() {
        long now = System.currentTimeMillis();
        long idleMs = (long) (plugin.getConfig().getDouble("energy.idle-after-seconds", 5) * 1000);
        double activeRate = plugin.getConfig().getDouble("energy.regen-active-per-second", 1.0);
        double idleRate = plugin.getConfig().getDouble("energy.regen-idle-per-second", 2.0);

        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData pd = data.get(p);
            if (pd.getCurrent().isEmpty() || !pd.isUnlocked(pd.getCurrent())) {
                continue;
            }
            int max = maxEnergy(pd);
            boolean idle = now - lastAbility.getOrDefault(p.getUniqueId(), 0L) >= idleMs;
            double perSecond = idle ? idleRate : activeRate;
            pd.setEnergy(Math.min(max, pd.getEnergy() + perSecond * 0.5));

            List<Ability> avail = available(pd);
            if (avail.isEmpty()) {
                continue;
            }
            Ability a = avail.get(index(p, avail));
            double left = cooldownLeft(p, a);
            String cd = left > 0 ? String.format("%.1fs", left) : "Ready";
            String text = ChatColor.AQUA + a.getDisplayName()
                    + ChatColor.GRAY + "  |  "
                    + ChatColor.BLUE + "CE " + (int) pd.getEnergy() + "/" + max
                    + ChatColor.GRAY + "  |  "
                    + (left > 0 ? ChatColor.RED : ChatColor.GREEN) + cd;
            p.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(text));
        }
    }

    // ---------- Targeting helpers ----------

    private boolean isOwnPet(Entity e, Player owner) {
        return e instanceof Tameable && owner.equals(((Tameable) e).getOwner());
    }

    private List<LivingEntity> enemiesNear(Player self, Location center, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : center.getWorld().getNearbyEntities(center, radius, radius, radius)) {
            if (!(e instanceof LivingEntity)) {
                continue;
            }
            if (e instanceof ArmorStand || e.equals(self) || isOwnPet(e, self)) {
                continue;
            }
            out.add((LivingEntity) e);
        }
        return out;
    }

    // Closest living entity roughly in front of the player's crosshair
    private LivingEntity findTarget(Player p, double range) {
        Location eye = p.getEyeLocation();
        Vector look = eye.getDirection().normalize();
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity e : enemiesNear(p, eye, range)) {
            Vector to = e.getEyeLocation().toVector().subtract(eye.toVector());
            double dist = to.length();
            if (dist < 0.5 || dist > range) {
                continue;
            }
            if (look.dot(to.clone().normalize()) < 0.9) {
                continue;
            }
            if (dist < bestDist) {
                best = e;
                bestDist = dist;
            }
        }
        return best;
    }

    private Location aimPoint(Player p, double distance) {
        Location eye = p.getEyeLocation();
        return eye.add(eye.getDirection().multiply(distance));
    }

    // ---------- Ability effects ----------

    private void execute(Ability a, Player p, LivingEntity target) {
        switch (a) {
            case DISMANTLE:
                dismantle(p);
                break;
            case CLEAVE:
                cleave(p);
                break;
            case MALEVOLENT_SHRINE:
                shrine(p);
                break;
            case BLUE:
                blue(p);
                break;
            case RED:
                red(p);
                break;
            case INFINITY:
                infinity(p);
                break;
            case DIVINE_DOGS:
                divineDogs(p, target);
                break;
            case NUE:
                nue(p, target);
                break;
            case TOAD:
                toad(p);
                break;
            default:
                break;
        }
    }

    // Long line slash, hits everything along 20 blocks in front
    private void dismantle(Player p) {
        World w = p.getWorld();
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        Set<LivingEntity> hit = new HashSet<>();
        for (double i = 1; i <= 20; i += 0.5) {
            Location point = eye.clone().add(d.clone().multiply(i));
            w.spawnParticle(Particle.CRIT, point, 2);
            hit.addAll(enemiesNear(p, point, 1.5));
        }
        for (LivingEntity e : hit) {
            e.damage(8.0, p);
        }
    }

    // Short close-range slash in a cone in front of the player
    private void cleave(Player p) {
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, eye.clone().add(d.clone().multiply(2)), 1);
        for (LivingEntity e : enemiesNear(p, p.getLocation(), 4)) {
            Vector to = e.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
            if (to.lengthSquared() == 0) {
                continue;
            }
            if (d.dot(to.normalize()) > 0.5) {
                e.damage(5.0, p);
            }
        }
    }

    // Domain: 5 seconds of damage to everything nearby
    private void shrine(final Player p) {
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!p.isOnline() || ticks >= 100) {
                    cancel();
                    return;
                }
                Location c = p.getLocation();
                c.getWorld().spawnParticle(Particle.SPELL_WITCH, c.clone().add(0, 1, 0), 6, 0.5, 0.5, 0.5, 0);
                if (ticks % 20 == 0) {
                    for (LivingEntity e : enemiesNear(p, c, 6)) {
                        e.damage(3.0, p);
                    }
                }
                ticks++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // Pulls nearby players and mobs toward a point in front of you
    private void blue(Player p) {
        Location center = aimPoint(p, 12);
        center.getWorld().spawnParticle(Particle.PORTAL, center, 60);
        for (LivingEntity e : enemiesNear(p, center, 8)) {
            Vector pull = center.toVector().subtract(e.getLocation().toVector());
            if (pull.lengthSquared() < 0.01) {
                continue;
            }
            e.setVelocity(pull.normalize().multiply(1.2));
            e.damage(4.0, p);
        }
    }

    // Blast at a point in front of you, big damage and knockback
    private void red(Player p) {
        Location center = aimPoint(p, 12);
        center.getWorld().spawnParticle(Particle.EXPLOSION_LARGE, center, 3);
        for (LivingEntity e : enemiesNear(p, center, 4)) {
            e.damage(12.0, p);
            Vector push = e.getLocation().toVector().subtract(center.toVector());
            if (push.lengthSquared() < 0.01) {
                push = new Vector(0, 1, 0);
            }
            e.setVelocity(push.normalize().multiply(1.5).setY(0.6));
        }
    }

    // Barrier: for 5 seconds, anything that gets close is pushed away
    private void infinity(final Player p) {
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!p.isOnline() || ticks >= 100) {
                    cancel();
                    return;
                }
                ticks++;
                if (ticks % 5 != 0) {
                    return;
                }
                Location c = p.getLocation();
                c.getWorld().spawnParticle(Particle.ENCHANTMENT_TABLE, c.clone().add(0, 1, 0), 20, 1, 1, 1, 0);
                for (LivingEntity e : enemiesNear(p, c, 3)) {
                    Vector push = e.getLocation().toVector().subtract(c.toVector());
                    if (push.lengthSquared() < 0.01) {
                        continue;
                    }
                    e.setVelocity(push.normalize().multiply(1.0).setY(0.3));
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // Two temporary wolves owned by you attack the target, then despawn after 20 seconds
    private void divineDogs(Player p, LivingEntity target) {
        World w = p.getWorld();
        for (int i = 0; i < 2; i++) {
            Location spawn = p.getLocation().add(i == 0 ? 1.5 : -1.5, 0, 0);
            Wolf wolf = w.spawn(spawn, Wolf.class);
            wolf.setOwner(p);
            wolf.setTamed(true);
            wolf.setAngry(true);
            wolf.setTarget(target);
            final Wolf dog = wolf;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (dog.isValid()) {
                    dog.remove();
                }
            }, 400L);
        }
    }

    // Lightning on the target with a short slow
    private void nue(Player p, LivingEntity target) {
        target.getWorld().strikeLightning(target.getLocation());
        target.damage(4.0, p);
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 40, 4));
    }

    // Leap forward, then damage what is near you when you land
    private void toad(final Player p) {
        Vector dir = p.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 0.01) {
            dir = new Vector(0, 0, 1);
        }
        Vector leap = dir.normalize().multiply(1.4);
        leap.setY(0.6);
        p.setVelocity(leap);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks++;
                if (!p.isOnline() || ticks > 60) {
                    cancel();
                    return;
                }
                if (ticks > 5 && p.isOnGround()) {
                    p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 30, 1, 0.2, 1, 0);
                    for (LivingEntity e : enemiesNear(p, p.getLocation(), 2.5)) {
                        e.damage(7.0, p);
                    }
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}