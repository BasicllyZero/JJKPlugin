package com.example.jjk;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Wolf;
import org.bukkit.plugin.java.JavaPlugin;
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
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

public final class AbilityEffects {

    public static final double TARGET_RANGE = 20.0;

    // Hakari's Jackpot Rush: players currently rolling again on melee hits, and when it ends
    private static final Map<UUID, Long> RUSH_UNTIL = new HashMap<>();

    // True only while an ability is dealing damage. Bukkit fires the damage event synchronously,
    // so CombatListener can read this to tell ability hits apart from melee hits.
    private static boolean abilityHit = false;

    private AbilityEffects() {
    }

    // ---------- State read by CombatListener ----------

    public static boolean isAbilityHit() {
        return abilityHit;
    }

    public static boolean isRushing(UUID id) {
        Long until = RUSH_UNTIL.get(id);
        return until != null && System.currentTimeMillis() < until;
    }

    public static void clearRush(UUID id) {
        RUSH_UNTIL.remove(id);
    }

    // Every ability hit goes through here
    private static void hurt(Player p, LivingEntity e, double amount) {
        abilityHit = true;
        try {
            e.damage(amount, p);
        } finally {
            abilityHit = false;
        }
    }

    // ---------- Targeting helpers ----------

    private static boolean isOwnPet(Entity e, Player owner) {
        return e instanceof Tameable && owner.equals(((Tameable) e).getOwner());
    }

    // Our own Mahoraga is not a valid target for our abilities
    private static boolean isOwnMahoraga(Entity e) {
        return e instanceof IronGolem && "Mahoraga".equals(e.getCustomName());
    }

    public static List<LivingEntity> enemiesNear(Player self, Location center, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        World world = center.getWorld();
        if (world == null) {
            return out;
        }
        for (Entity e : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!(e instanceof LivingEntity)) {
                continue;
            }
            if (e instanceof ArmorStand || e.equals(self) || isOwnPet(e, self) || isOwnMahoraga(e)) {
                continue;
            }
            out.add((LivingEntity) e);
        }
        return out;
    }

    // Closest living entity roughly in front of the player's crosshair
    public static LivingEntity findTarget(Player p, double range) {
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

    private static boolean inFront(Vector d, Location eye, LivingEntity e, double minDot) {
        Vector to = e.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
        if (to.lengthSquared() < 0.01) {
            return false;
        }
        return d.dot(to.normalize()) > minDot;
    }

    private static Location aimPoint(Player p, double distance) {
        Location eye = p.getEyeLocation();
        return eye.add(eye.getDirection().multiply(distance));
    }

    // ---------- Shared shapes ----------

    // Moves a point forward each tick. Calls onImpact on the first enemy hit or when out of steps.
    private static void launch(JavaPlugin plugin, Player p, Particle trail, int maxSteps, double stepSize,
                               Consumer<Location> onImpact) {
        final Location start = p.getEyeLocation();
        final Vector dir = start.getDirection().normalize();
        new BukkitRunnable() {
            Location point = start.clone();
            int steps = 0;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    cancel();
                    return;
                }
                point.add(dir.clone().multiply(stepSize));
                steps++;
                point.getWorld().spawnParticle(trail, point, 3, 0.1, 0.1, 0.1, 0);
                boolean hitSomething = !enemiesNear(p, point, 1.2).isEmpty();
                if (hitSomething || steps >= maxSteps) {
                    onImpact.accept(point.clone());
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // Damage and knockback in a sphere around a point
    private static void explode(Player p, Location center, double radius, double damage, double knockback) {
        center.getWorld().spawnParticle(Particle.EXPLOSION_LARGE, center, 2);
        for (LivingEntity e : enemiesNear(p, center, radius)) {
            hurt(p, e, damage);
            Vector push = e.getLocation().toVector().subtract(center.toVector());
            if (push.lengthSquared() < 0.01) {
                push = new Vector(0, 1, 0);
            }
            e.setVelocity(push.normalize().multiply(knockback).setY(0.4));
        }
    }

    // Pulls enemies toward a point and damages them
    private static void pullToward(Player p, Location center, double radius, double strength, double damage) {
        center.getWorld().spawnParticle(Particle.PORTAL, center, 60, 1, 1, 1, 0.5);
        for (LivingEntity e : enemiesNear(p, center, radius)) {
            Vector pull = center.toVector().subtract(e.getLocation().toVector());
            if (pull.lengthSquared() < 0.01) {
                continue;
            }
            e.setVelocity(pull.normalize().multiply(strength));
            hurt(p, e, damage);
        }
    }

    // ---------- Jackpot rolls (Hakari) ----------

    // Most rolls are weak, some are strong, and 1 in 100 is a JACKPOT (4x)
    public static double jackpotRoll(Player p) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double roll = r.nextDouble();
        if (roll < 0.60) {
            return 0.5 + r.nextDouble() * 0.5;
        }
        if (roll < 0.90) {
            return 1.0 + r.nextDouble() * 0.5;
        }
        if (roll < 0.99) {
            return 1.5 + r.nextDouble();
        }
        if (p != null) {
            p.sendMessage(ChatColor.GOLD + "JACKPOT!");
        }
        return 4.0;
    }

    private static void jackpotHit(Player p, LivingEntity e, double dmg) {
        hurt(p, e, dmg * jackpotRoll(p));
    }

    // ---------- Dispatch ----------

    // dmg is the already-scaled damage for this cast (level and Output applied)
    public static void run(JavaPlugin plugin, Ability a, Player p, LivingEntity target, int variant, double dmg) {
        switch (a) {
            case DISMANTLE:
                dismantle(p, variant, dmg);
                break;
            case CLEAVE:
                cleave(p, variant, dmg);
                break;
            case MALEVOLENT_SHRINE:
                shrine(plugin, p, variant, dmg);
                break;
            case WORLD_CUTTING_SLASH:
                worldCuttingSlash(p, dmg);
                break;
            case BLUE:
                blue(plugin, p, variant, dmg);
                break;
            case RED:
                red(plugin, p, variant, dmg);
                break;
            case INFINITY:
                infinity(plugin, p, variant, dmg);
                break;
            case HOLLOW_PURPLE:
                hollowPurple(plugin, p, dmg);
                break;
            case DIVINE_DOGS:
                divineDogs(plugin, p, target, variant, dmg);
                break;
            case NUE:
                nue(plugin, p, target, variant, dmg);
                break;
            case TOAD:
                toad(plugin, p, variant, dmg);
                break;
            case MAHORAGA:
                mahoraga(plugin, p, dmg);
                break;
            case SLOT_STRIKE:
                slotStrike(plugin, p, variant, dmg);
                break;
            case LUCKY_SEVEN:
                luckySeven(p, variant, dmg);
                break;
            case JACKPOT_DOMAIN:
                jackpotDomain(plugin, p, variant, dmg);
                break;
            case JACKPOT_RUSH:
                jackpotRush(p, dmg);
                break;
            default:
                break;
        }
    }

    // ---------- Sukuna ----------

    // Line: slash 20 blocks ahead. Wide: sweeping cone up to 12 blocks.
    private static void dismantle(Player p, int variant, double dmg) {
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        Set<LivingEntity> hit = new HashSet<>();
        if (variant == 1) {
            for (LivingEntity e : enemiesNear(p, p.getLocation(), 12)) {
                if (inFront(d, eye, e, 0.3)) {
                    hit.add(e);
                }
            }
            for (double i = 1; i <= 12; i += 1) {
                eye.getWorld().spawnParticle(Particle.SWEEP_ATTACK, eye.clone().add(d.clone().multiply(i)), 1);
            }
        } else {
            for (double i = 1; i <= 20; i += 0.5) {
                Location point = eye.clone().add(d.clone().multiply(i));
                eye.getWorld().spawnParticle(Particle.CRIT, point, 2);
                hit.addAll(enemiesNear(p, point, 1.8));
            }
        }
        for (LivingEntity e : hit) {
            hurt(p, e, dmg);
        }
    }

    // Quick: short cone. Sweep: full circle around you.
    private static void cleave(Player p, int variant, double dmg) {
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        if (variant == 1) {
            p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, p.getLocation().add(0, 1, 0), 6, 1.5, 0.5, 1.5, 0);
            for (LivingEntity e : enemiesNear(p, p.getLocation(), 3.5)) {
                hurt(p, e, dmg * 0.8);
            }
        } else {
            p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, eye.clone().add(d.clone().multiply(2)), 1);
            for (LivingEntity e : enemiesNear(p, p.getLocation(), 4.5)) {
                if (inFront(d, eye, e, 0.4)) {
                    hurt(p, e, dmg);
                }
            }
        }
    }

    // Domain: 5 seconds of pulses around you. Pulse: one big burst.
    private static void shrine(JavaPlugin plugin, Player p, int variant, double dmg) {
        if (variant == 1) {
            Location c = p.getLocation();
            c.getWorld().spawnParticle(Particle.SPELL_WITCH, c.clone().add(0, 1, 0), 60, 4, 1, 4, 0);
            for (LivingEntity e : enemiesNear(p, c, 9)) {
                hurt(p, e, dmg * 2.0);
            }
            return;
        }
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
                    for (LivingEntity e : enemiesNear(p, c, 7)) {
                        hurt(p, e, dmg);
                    }
                }
                ticks++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // Awakening: a very long slash that cuts through everything in its path
    private static void worldCuttingSlash(Player p, double dmg) {
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        Set<LivingEntity> hit = new HashSet<>();
        for (double i = 1; i <= 40; i += 1) {
            Location point = eye.clone().add(d.clone().multiply(i));
            point.getWorld().spawnParticle(Particle.SWEEP_ATTACK, point, 1);
            hit.addAll(enemiesNear(p, point, 2.5));
        }
        for (LivingEntity e : hit) {
            hurt(p, e, dmg);
        }
    }

    // ---------- Gojo ----------

    // Pull: drags enemies toward a point ahead. Orb: a slow sphere that pulls on impact.
    private static void blue(JavaPlugin plugin, Player p, int variant, double dmg) {
        if (variant == 1) {
            launch(plugin, p, Particle.PORTAL, 30, 1.0, loc -> {
                pullToward(p, loc, 6, 1.0, dmg);
            });
            return;
        }
        pullToward(p, aimPoint(p, 12), 8, 1.2, dmg * 0.5);
    }

    // Bullet: flies forward and explodes on impact. Blast: charges, then explodes on you.
    private static void red(JavaPlugin plugin, Player p, int variant, double dmg) {
        if (variant == 1) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 30, 0));
            new BukkitRunnable() {
                int ticks = 0;

                @Override
                public void run() {
                    if (!p.isOnline()) {
                        cancel();
                        return;
                    }
                    Location c = p.getLocation();
                    c.getWorld().spawnParticle(Particle.FLAME, c.clone().add(0, 1, 0), 8, 0.5, 0.5, 0.5, 0.02);
                    ticks++;
                    if (ticks >= 20) {
                        explode(p, p.getLocation().add(0, 1, 0), 5.0, dmg * 1.5, 1.6);
                        cancel();
                    }
                }
            }.runTaskTimer(plugin, 0L, 1L);
            return;
        }
        launch(plugin, p, Particle.FLAME, 30, 1.2, loc -> explode(p, loc, 3.0, dmg, 1.2));
    }

    // Repel: pushes anything close to you away. Slow: a field that slows and damages.
    private static void infinity(JavaPlugin plugin, Player p, int variant, double dmg) {
        final boolean repel = variant != 1;
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!p.isOnline() || ticks >= 100) {
                    cancel();
                    return;
                }
                ticks++;
                Location c = p.getLocation();
                if (repel) {
                    if (ticks % 5 != 0) {
                        return;
                    }
                    c.getWorld().spawnParticle(Particle.ENCHANTMENT_TABLE, c.clone().add(0, 1, 0), 20, 1, 1, 1, 0);
                    for (LivingEntity e : enemiesNear(p, c, 3)) {
                        Vector push = e.getLocation().toVector().subtract(c.toVector());
                        if (push.lengthSquared() < 0.01) {
                            continue;
                        }
                        e.setVelocity(push.normalize().multiply(1.0).setY(0.3));
                        hurt(p, e, dmg * 0.25);
                    }
                } else {
                    if (ticks % 20 != 0) {
                        return;
                    }
                    c.getWorld().spawnParticle(Particle.PORTAL, c, 40, 3, 1, 3, 0.2);
                    for (LivingEntity e : enemiesNear(p, c, 5)) {
                        e.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 50, 2));
                        hurt(p, e, dmg * 0.5);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // Awakening: a slow purple sphere with a huge blast on impact
    private static void hollowPurple(JavaPlugin plugin, Player p, double dmg) {
        launch(plugin, p, Particle.PORTAL, 40, 1.0, loc -> {
            explode(p, loc, 6.0, dmg, 2.5);
            loc.getWorld().spawnParticle(Particle.EXPLOSION_HUGE, loc, 3);
        });
    }

    // ---------- Megumi (Ten Shadows) ----------

    // Pack: 2 wolves. Hunt: 3 wolves. They attack the target and despawn after 20 seconds.
    private static void divineDogs(JavaPlugin plugin, Player p, LivingEntity target, int variant, double dmg) {
        if (target == null) {
            return;
        }
        int count = variant == 1 ? 3 : 2;
        World w = p.getWorld();
        for (int i = 0; i < count; i++) {
            double angle = (2 * Math.PI / count) * i;
            Location spawn = p.getLocation().add(Math.cos(angle) * 1.5, 0, Math.sin(angle) * 1.5);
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
        hurt(p, target, dmg * 0.5);
    }

    // Strike: one lightning bolt with a short slow. Storm: three bolts, one per second.
    private static void nue(JavaPlugin plugin, Player p, LivingEntity target, int variant, double dmg) {
        if (target == null) {
            return;
        }
        if (variant != 1) {
            target.getWorld().strikeLightning(target.getLocation());
            hurt(p, target, dmg);
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 40, 4));
            return;
        }
        new BukkitRunnable() {
            int strikes = 0;

            @Override
            public void run() {
                if (!target.isValid() || strikes >= 3) {
                    cancel();
                    return;
                }
                target.getWorld().strikeLightning(target.getLocation());
                hurt(p, target, dmg * 0.6);
                strikes++;
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    // Leap: jump forward and damage what is near you when you land.
    // Slam: jump straight up and crash down on a bigger area.
    private static void toad(JavaPlugin plugin, Player p, int variant, double dmg) {
        Vector leap;
        final double radius;
        final double power;
        if (variant == 1) {
            leap = new Vector(0, 1.0, 0);
            radius = 4.0;
            power = dmg * 1.5;
        } else {
            Vector dir = p.getLocation().getDirection().setY(0);
            if (dir.lengthSquared() < 0.01) {
                dir = new Vector(0, 0, 1);
            }
            leap = dir.normalize().multiply(1.4).setY(0.6);
            radius = 2.5;
            power = dmg;
        }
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
                    Location land = p.getLocation();
                    land.getWorld().spawnParticle(Particle.CLOUD, land, 30, 1, 0.2, 1, 0);
                    for (LivingEntity e : enemiesNear(p, land, radius)) {
                        hurt(p, e, power);
                    }
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // Awakening: summons Mahoraga, which charges the nearest enemy for 20 seconds
    private static void mahoraga(JavaPlugin plugin, Player p, double dmg) {
        Location spawn = p.getLocation().add(2, 0, 0);
        IronGolem golem = p.getWorld().spawn(spawn, IronGolem.class);
        golem.setCustomName("Mahoraga");
        golem.setCustomNameVisible(true);

        LivingEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity e : enemiesNear(p, p.getLocation(), 15)) {
            double dist = e.getLocation().distanceSquared(p.getLocation());
            if (dist < best) {
                best = dist;
                nearest = e;
            }
        }
        if (nearest != null) {
            golem.setTarget(nearest);
            hurt(p, nearest, dmg);
        }

        final IronGolem g = golem;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (g.isValid()) {
                g.remove();
            }
        }, 400L);
    }

    // ---------- Hakari (Jackpot) ----------

    // Triple: three quick cone hits, each rolled. Burst: one heavy roll in front with knockback.
    private static void slotStrike(final JavaPlugin plugin, final Player p, int variant, final double dmg) {
        if (variant == 1) {
            Location eye = p.getEyeLocation();
            Vector d = eye.getDirection().normalize();
            Location point = eye.clone().add(d.clone().multiply(3));
            point.getWorld().spawnParticle(Particle.EXPLOSION_LARGE, point, 1);
            for (LivingEntity e : enemiesNear(p, point, 3.0)) {
                jackpotHit(p, e, dmg * 1.4);
                Vector push = e.getLocation().toVector().subtract(point.toVector());
                if (push.lengthSquared() > 0.01) {
                    e.setVelocity(push.normalize().multiply(1.0).setY(0.4));
                }
            }
            return;
        }
        new BukkitRunnable() {
            int hits = 0;

            @Override
            public void run() {
                if (!p.isOnline() || hits >= 3) {
                    cancel();
                    return;
                }
                Location eye = p.getEyeLocation();
                Vector d = eye.getDirection().normalize();
                p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, eye.clone().add(d.clone().multiply(1.5)), 1);
                for (LivingEntity e : enemiesNear(p, p.getLocation(), 4.0)) {
                    if (inFront(d, eye, e, 0.3)) {
                        jackpotHit(p, e, dmg * 0.6);
                    }
                }
                hits++;
            }
        }.runTaskTimer(plugin, 0L, 6L);
    }

    // Spread: a wide cone of rolls. Pierce: a long line that hits everything in it.
    private static void luckySeven(Player p, int variant, double dmg) {
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        if (variant == 1) {
            Set<LivingEntity> hit = new HashSet<>();
            for (double i = 1; i <= 25; i += 0.75) {
                Location point = eye.clone().add(d.clone().multiply(i));
                point.getWorld().spawnParticle(Particle.FIREWORKS_SPARK, point, 2);
                hit.addAll(enemiesNear(p, point, 1.5));
            }
            for (LivingEntity e : hit) {
                jackpotHit(p, e, dmg * 1.2);
            }
        } else {
            for (double i = 1; i <= 14; i += 1) {
                eye.getWorld().spawnParticle(Particle.FIREWORKS_SPARK, eye.clone().add(d.clone().multiply(i)), 2);
            }
            for (LivingEntity e : enemiesNear(p, p.getLocation(), 14)) {
                if (inFront(d, eye, e, 0.5)) {
                    jackpotHit(p, e, dmg);
                }
            }
        }
    }

    // Spin: every 2 seconds, each enemy in the field is rolled and slowed.
    // Lock: no rolls, but a heavy slow and weakness for the whole field.
    private static void jackpotDomain(final JavaPlugin plugin, final Player p, final int variant, final double dmg) {
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!p.isOnline() || ticks >= 160) {
                    cancel();
                    return;
                }
                Location c = p.getLocation();
                if (ticks % 10 == 0) {
                    c.getWorld().spawnParticle(Particle.SPELL_WITCH, c.clone().add(0, 1, 0), 40, 6, 1, 6, 0);
                }
                if (ticks % 40 == 0) {
                    for (LivingEntity e : enemiesNear(p, c, 7)) {
                        if (variant == 1) {
                            e.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 50, 2));
                            e.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 50, 0));
                            hurt(p, e, dmg * 0.3);
                        } else {
                            e.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 50, 0));
                            jackpotHit(p, e, dmg * 0.8);
                        }
                    }
                }
                ticks++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // Awakening: an instant big roll on everything nearby, then 10 seconds where
    // every melee hit you land rolls again (CombatListener checks isRushing).
    private static void jackpotRush(Player p, double dmg) {
        RUSH_UNTIL.put(p.getUniqueId(), System.currentTimeMillis() + 10_000L);
        Location c = p.getLocation();
        c.getWorld().spawnParticle(Particle.FIREWORKS_SPARK, c.clone().add(0, 1, 0), 120, 4, 2, 4, 0.2);
        for (LivingEntity e : enemiesNear(p, c, 6)) {
            jackpotHit(p, e, dmg * 2.0);
        }
    }
}