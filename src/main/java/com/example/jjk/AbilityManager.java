package com.example.jjk;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class AbilityManager {

    private static final double OUTPUT_PER_CAST = 2.0;
    private static final double FOCUS_PER_CAST = 20.0;
    private static final double OUTPUT_DAMAGE_BONUS = 0.5; // +50% damage at full Output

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

    // Abilities the player can use right now: level reached, and Awakening moves need full Output
    public List<Ability> available(PlayerData pd) {
        List<Ability> out = new ArrayList<>();
        String key = pd.getCurrent();
        if (key.isEmpty()) {
            return out;
        }
        int level = pd.getLevel(key);
        double output = pd.getOutput(key);
        for (Ability a : Ability.forCharacter(key)) {
            if (level < a.getUnlockLevel()) {
                continue;
            }
            if (a.requiresAwakening() && !Stats.isAwakened(output)) {
                continue;
            }
            out.add(a);
        }
        return out;
    }

    public void resetSelection(Player p) {
        selected.remove(p.getUniqueId());
    }

    private int index(Player p, List<Ability> list) {
        return selected.getOrDefault(p.getUniqueId(), 0) % list.size();
    }

    private Ability current(Player p, PlayerData pd) {
        List<Ability> avail = available(pd);
        if (avail.isEmpty()) {
            return null;
        }
        return avail.get(index(p, avail));
    }

    private int variantOf(PlayerData pd, Ability a) {
        return pd.getVariant(a.getKey()) % a.variantCount();
    }

    // Shift + right-click: next ability
    public void cycle(Player p) {
        PlayerData pd = data.get(p);
        if (pd.getCurrent().isEmpty()) {
            p.sendMessage(ChatColor.RED + "Pick a character first with /jjk pick.");
            return;
        }
        List<Ability> avail = available(pd);
        if (avail.size() < 2) {
            p.sendMessage(ChatColor.GRAY + "You only have one ability available right now.");
            return;
        }
        int next = (index(p, avail) + 1) % avail.size();
        selected.put(p.getUniqueId(), next);
        p.sendMessage(ChatColor.AQUA + "Ability: " + avail.get(next).getDisplayName());
    }

    // F (swap hands): next variant of the current ability
    public void cycleVariant(Player p) {
        PlayerData pd = data.get(p);
        Ability a = current(p, pd);
        if (a == null) {
            p.sendMessage(ChatColor.RED + "No ability selected.");
            return;
        }
        if (a.variantCount() < 2) {
            p.sendMessage(ChatColor.GRAY + a.getDisplayName() + " has no variants.");
            return;
        }
        int next = (pd.getVariant(a.getKey()) + 1) % a.variantCount();
        pd.setVariant(a.getKey(), next);
        p.sendMessage(ChatColor.LIGHT_PURPLE + a.getDisplayName() + ChatColor.GRAY + " variant: "
                + ChatColor.LIGHT_PURPLE + a.variantName(next));
    }

    // ---------- Energy, cooldowns, damage ----------

    // 100% energy gives half the cooldown, 50% gives the base, 0% gives double
    private double energyCooldownFactor(PlayerData pd, String charKey) {
        double max = Stats.maxEnergy(pd.getLevel(charKey));
        double percent = pd.getEnergy() * 100.0 / max;
        if (percent >= 50) {
            return 1.0 - (percent - 50) / 100.0;
        }
        return 1.0 + (50 - percent) / 50.0;
    }

    private double cooldownSeconds(PlayerData pd, String charKey, Ability a) {
        int level = pd.getLevel(charKey);
        double focusFactor = 1.0 - Stats.focusCooldownReduction(pd.getFocus());
        return a.getBaseCooldown() * Stats.cooldownMultiplier(level)
                * energyCooldownFactor(pd, charKey) * focusFactor;
    }

    private double damageFor(PlayerData pd, String charKey, Ability a) {
        int level = pd.getLevel(charKey);
        double outputBonus = 1.0 + OUTPUT_DAMAGE_BONUS * pd.getOutput(charKey) / Stats.MAX_OUTPUT;
        return a.getBaseDamage() * Stats.damageMultiplier(level) * outputBonus;
    }

    private String key(Player p, Ability a) {
        return p.getUniqueId() + ":" + a.name();
    }

    private double cooldownLeft(Player p, Ability a) {
        long ready = cooldownUntil.getOrDefault(key(p, a), 0L);
        return Math.max(0, ready - System.currentTimeMillis()) / 1000.0;
    }

    // ---------- Casting ----------

    public void cast(Player p) {
        PlayerData pd = data.get(p);
        String charKey = pd.getCurrent();
        if (charKey.isEmpty()) {
            p.sendMessage(ChatColor.RED + "Pick a character first with /jjk pick.");
            return;
        }
        Ability a = current(p, pd);
        if (a == null) {
            p.sendMessage(ChatColor.RED + "No abilities available.");
            return;
        }
        long now = System.currentTimeMillis();

        long ready = cooldownUntil.getOrDefault(key(p, a), 0L);
        if (now < ready) {
            p.sendMessage(ChatColor.RED + a.getDisplayName() + " is on cooldown ("
                    + String.format("%.1f", (ready - now) / 1000.0) + "s).");
            return;
        }

        int level = pd.getLevel(charKey);
        double cost = a.getBaseCost() * Stats.costMultiplier(level);
        if (pd.getEnergy() < cost) {
            p.sendMessage(ChatColor.RED + "Not enough cursed energy (needs " + (int) Math.ceil(cost) + ").");
            return;
        }

        LivingEntity target = null;
        if (a.needsTarget()) {
            target = AbilityEffects.findTarget(p, AbilityEffects.TARGET_RANGE);
            if (target == null) {
                p.sendMessage(ChatColor.RED + "No target in front of you.");
                return;
            }
        }

        // Cooldown is worked out before paying, so it uses the energy and Focus you had
        double cdMs = cooldownSeconds(pd, charKey, a) * 1000.0;
        double dmg = damageFor(pd, charKey, a);
        int variant = variantOf(pd, a);

        pd.setEnergy(pd.getEnergy() - cost);
        pd.setFocus(pd.getFocus() - FOCUS_PER_CAST);
        pd.setOutput(charKey, pd.getOutput(charKey) + OUTPUT_PER_CAST);
        cooldownUntil.put(key(p, a), now + (long) cdMs);
        lastAbility.put(p.getUniqueId(), now);
        pd.markCombat();

        AbilityEffects.run(plugin, a, p, target, variant, dmg);
        plugin.grantXp(p, plugin.getConfig().getInt("xp.ability-use", 5));
    }

    // ---------- Regen and action bar (every 0.5 seconds) ----------

    public void tick() {
        long now = System.currentTimeMillis();
        long idleMs = (long) (plugin.getConfig().getDouble("energy.idle-after-seconds", 5) * 1000);
        double activeRate = plugin.getConfig().getDouble("energy.regen-active-per-second", 1.0);
        double idleRate = plugin.getConfig().getDouble("energy.regen-idle-per-second", 2.0);

        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData pd = data.get(p);
            String charKey = pd.getCurrent();
            if (charKey.isEmpty() || !pd.isUnlocked(charKey)) {
                continue;
            }
            double max = Stats.maxEnergy(pd.getLevel(charKey));
            boolean idle = now - lastAbility.getOrDefault(p.getUniqueId(), 0L) >= idleMs;
            double perSecond = idle ? idleRate : activeRate;
            pd.setEnergy(Math.min(max, pd.getEnergy() + perSecond * 0.5));

            Ability a = current(p, pd);
            if (a == null) {
                continue;
            }
            double left = cooldownLeft(p, a);
            String cd = left > 0 ? String.format("%.1fs", left) : "Ready";
            String variant = a.variantCount() > 1 ? " [" + a.variantName(variantOf(pd, a)) + "]" : "";
            String text = ChatColor.AQUA + a.getDisplayName() + variant
                    + ChatColor.GRAY + " | "
                    + ChatColor.BLUE + "CE " + (int) pd.getEnergy() + "/" + (int) max
                    + ChatColor.GRAY + " | "
                    + ChatColor.GOLD + "Out " + (int) pd.getOutput(charKey)
                    + ChatColor.GRAY + " | "
                    + ChatColor.LIGHT_PURPLE + "Foc " + (int) pd.getFocus()
                    + ChatColor.GRAY + " | "
                    + (left > 0 ? ChatColor.RED : ChatColor.GREEN) + cd;
            p.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(text));
        }
    }
}