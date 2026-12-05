package com.example.jjk;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.Random;

public class JJKPlugin extends JavaPlugin implements Listener {

    private DataManager dataManager;
    private ItemManager itemManager;
    private AbilityManager abilityManager;
    private UnlockListener unlockListener;
    private CombatListener combatListener;
    private JackpotListener jackpotListener;
    private final Random random = new Random();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataManager = new DataManager(this);
        dataManager.load();
        itemManager = new ItemManager();
        abilityManager = new AbilityManager(this, dataManager);
        unlockListener = new UnlockListener(this, dataManager);
        combatListener = new CombatListener(this, dataManager);
        // JackpotListener registers its own events and tick in its constructor
        jackpotListener = new JackpotListener(this, dataManager);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(unlockListener, this);
        getServer().getPluginManager().registerEvents(combatListener, this);

        getCommand("jjk").setExecutor(this);
        getCommand("gamble").setExecutor(this);

        // Energy regen and action bar, every 0.5 seconds
        Bukkit.getScheduler().runTaskTimer(this, abilityManager::tick, 10L, 10L);
        // Survival XP check and Focus charging, every second
        Bukkit.getScheduler().runTaskTimer(this, unlockListener::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, combatListener::tick, 20L, 20L);
        // Autosave every 5 minutes (also rewrites savedata)
        Bukkit.getScheduler().runTaskTimer(this, dataManager::save, 6000L, 6000L);
        // Picks up an uploaded -savedata file while the server is running, every 10 seconds
        Bukkit.getScheduler().runTaskTimer(this, () -> dataManager.checkImport(), 200L, 200L);

        getLogger().info("JJKPlugin enabled.");
    }

    @Override
    public void onDisable() {
        if (dataManager != null) {
            dataManager.save();
        }
    }

    public DataManager getDataManager() {
        return dataManager;
    }

    public ItemManager getItemManager() {
        return itemManager;
    }

    // Gives XP to the player's current character (if unlocked) and announces level-ups
    public void grantXp(Player p, int amount) {
        PlayerData pd = dataManager.get(p);
        String current = pd.getCurrent();
        if (current.isEmpty() || !pd.isUnlocked(current)) {
            return;
        }
        int gained = pd.addXp(current, amount);
        if (gained > 0) {
            int level = pd.getLevel(current);
            p.sendMessage(ChatColor.GOLD + "Level up! " + ChatColor.AQUA + ItemManager.characterName(current)
                    + ChatColor.GOLD + " is now level " + level + ".");
            if (level == 5 || level == 10 || level == 40 || level == 50 || level == 60) {
                p.sendMessage(ChatColor.GOLD + "New ability unlocked!");
            }
        }
    }

    // ---------- Character names ----------

    // Accepts the character name or the CT name, with or without spaces. Returns null if unknown.
    static String resolveCharacter(String input) {
        String s = input.toLowerCase().replace(" ", "");
        switch (s) {
            case "sukuna":
            case "shrine":
                return "sukuna";
            case "gojo":
            case "limitless":
                return "gojo";
            case "megumi":
            case "tenshadows":
            case "shadows":
                return "tenshadows";
            case "hakari":
            case "jackpot":
            case "hakarijackpot":
                return "hakari";
            default:
                return null;
        }
    }

    private static String joinFrom(String[] args, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(args[i]);
        }
        return sb.toString();
    }

    private void invalidCharacter(Player p) {
        p.sendMessage(ChatColor.RED + "Unknown character. Try: Sukuna, Gojo, Megumi, or Hakari.");
    }

    // ---------- Commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // /jjk import also works from the console
        if (command.getName().equalsIgnoreCase("jjk") && args.length > 0 && args[0].equalsIgnoreCase("import")) {
            if (!sender.isOp()) {
                sender.sendMessage(ChatColor.RED + "Admins only.");
                return true;
            }
            String result = dataManager.checkImport();
            sender.sendMessage(result != null ? result
                    : "No -savedata file found in plugins/JJKPlugin. Upload your backup there, named -savedata.");
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage("Players only.");
            return true;
        }
        Player p = (Player) sender;

        if (command.getName().equalsIgnoreCase("gamble")) {
            jackpotListener.gamble(p);
            return true;
        }

        if (args.length == 0) {
            sendHelp(p);
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "pick":
                pick(p, args);
                break;
            case "unlock":
                adminUnlock(p, args);
                break;
            case "level":
                adminLevel(p, args);
                break;
            case "output":
                adminOutput(p, args);
                break;
            default:
                sendHelp(p);
                break;
        }
        return true;
    }

    private void sendHelp(Player p) {
        p.sendMessage(ChatColor.GOLD + "JJK commands:");
        p.sendMessage(ChatColor.GRAY + "/jjk pick <Sukuna|Gojo|Megumi|Hakari>  (CT names also work)");
        p.sendMessage(ChatColor.GRAY + "/jjk unlock [player] <character>  (admin)");
        p.sendMessage(ChatColor.GRAY + "/jjk level [player] <character> <1-100>  (admin)");
        p.sendMessage(ChatColor.GRAY + "/jjk output [player] <character> <0-100>  (admin)");
        p.sendMessage(ChatColor.GRAY + "/jjk import  (admin: import an uploaded -savedata file)");
        p.sendMessage(ChatColor.GRAY + "/gamble  (after Hakari's requirements are done)");
    }

    private void pick(Player p, String[] args) {
        if (args.length < 2) {
            sendHelp(p);
            return;
        }
        String key = resolveCharacter(joinFrom(args, 1));
        if (key == null) {
            invalidCharacter(p);
            return;
        }
        PlayerData pd = dataManager.get(p);
        if (!pd.isUnlocked(key)) {
            p.sendMessage(ChatColor.RED + "You haven't unlocked " + ItemManager.characterName(key) + " yet.");
            return;
        }
        itemManager.removeCharacterItems(p);
        pd.setCurrent(key);
        abilityManager.resetSelection(p);
        giveCharacterItem(p);
        p.sendMessage(ChatColor.AQUA + "You are now using " + ItemManager.characterName(key) + ".");
    }

    private void adminUnlock(Player p, String[] args) {
        if (!p.isOp()) {
            p.sendMessage(ChatColor.RED + "Admins only.");
            return;
        }
        Player target;
        String name;
        if (args.length == 2) {
            target = p;
            name = args[1];
        } else if (args.length == 3) {
            target = Bukkit.getPlayer(args[1]);
            name = args[2];
            if (target == null) {
                p.sendMessage(ChatColor.RED + "That player is not online.");
                return;
            }
        } else {
            sendHelp(p);
            return;
        }
        String key = resolveCharacter(name);
        if (key == null) {
            invalidCharacter(p);
            return;
        }
        dataManager.get(target).setUnlocked(key, true);
        target.sendMessage(ChatColor.GOLD + "Unlocked " + ItemManager.characterName(key) + ".");
        if (target != p) {
            p.sendMessage(ChatColor.GOLD + "Unlocked " + ItemManager.characterName(key)
                    + " for " + target.getName() + ".");
        }
    }

    private void adminLevel(Player p, String[] args) {
        if (!p.isOp()) {
            p.sendMessage(ChatColor.RED + "Admins only.");
            return;
        }
        Player target;
        String name;
        String levelText;
        if (args.length == 3) {
            target = p;
            name = args[1];
            levelText = args[2];
        } else if (args.length == 4) {
            target = Bukkit.getPlayer(args[1]);
            name = args[2];
            levelText = args[3];
            if (target == null) {
                p.sendMessage(ChatColor.RED + "That player is not online.");
                return;
            }
        } else {
            sendHelp(p);
            return;
        }
        String key = resolveCharacter(name);
        if (key == null) {
            invalidCharacter(p);
            return;
        }
        int level;
        try {
            level = Integer.parseInt(levelText);
        } catch (NumberFormatException e) {
            p.sendMessage(ChatColor.RED + "Level must be a number from 1 to " + PlayerData.MAX_LEVEL + ".");
            return;
        }
        if (level < 1 || level > PlayerData.MAX_LEVEL) {
            p.sendMessage(ChatColor.RED + "Level must be from 1 to " + PlayerData.MAX_LEVEL + ".");
            return;
        }
        PlayerData pd = dataManager.get(target);
        pd.setUnlocked(key, true);
        pd.setLevel(key, level);
        pd.setXp(key, 0);
        target.sendMessage(ChatColor.GOLD + ItemManager.characterName(key) + " is now level " + level + ".");
        if (target != p) {
            p.sendMessage(ChatColor.GOLD + target.getName() + "'s " + ItemManager.characterName(key)
                    + " is now level " + level + ".");
        }
    }

    // Sets Output directly, so Awakening can be tested without grinding
    private void adminOutput(Player p, String[] args) {
        if (!p.isOp()) {
            p.sendMessage(ChatColor.RED + "Admins only.");
            return;
        }
        Player target;
        String name;
        String valueText;
        if (args.length == 3) {
            target = p;
            name = args[1];
            valueText = args[2];
        } else if (args.length == 4) {
            target = Bukkit.getPlayer(args[1]);
            name = args[2];
            valueText = args[3];
            if (target == null) {
                p.sendMessage(ChatColor.RED + "That player is not online.");
                return;
            }
        } else {
            sendHelp(p);
            return;
        }
        String key = resolveCharacter(name);
        if (key == null) {
            invalidCharacter(p);
            return;
        }
        double value;
        try {
            value = Double.parseDouble(valueText);
        } catch (NumberFormatException e) {
            p.sendMessage(ChatColor.RED + "Output must be a number from 0 to " + (int) Stats.MAX_OUTPUT + ".");
            return;
        }
        PlayerData pd = dataManager.get(target);
        pd.setOutput(key, value);
        pd.markCombat(); // so the Output you just set doesn't start decaying straight away
        target.sendMessage(ChatColor.GOLD + ItemManager.characterName(key) + " Output is now "
                + (int) pd.getOutput(key) + ".");
        if (target != p) {
            p.sendMessage(ChatColor.GOLD + target.getName() + "'s Output is now " + (int) pd.getOutput(key) + ".");
        }
    }

    // Puts a fresh Netherstar in the inventory. Overflow is dropped at the player's feet.
    private void giveCharacterItem(Player p) {
        PlayerData pd = dataManager.get(p);
        String key = pd.getCurrent();
        if (key.isEmpty() || !pd.isUnlocked(key)) {
            return;
        }
        // Clears any old Netherstar first, so keepInventory or a double respawn can't duplicate it
        itemManager.removeCharacterItems(p);
        ItemStack item = itemManager.createCharacterItem(p, key);
        Map<Integer, ItemStack> left = p.getInventory().addItem(item);
        for (ItemStack overflow : left.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), overflow);
        }
    }

    // ---------- Item rules and events ----------

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player p = event.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();

        if (itemManager.isCharacterItem(hand)) {
            event.setCancelled(true);
            if (!itemManager.isOwnedBy(hand, p)) {
                p.sendMessage(ChatColor.RED + "This Netherstar belongs to someone else.");
                return;
            }
            if (p.isSneaking()) {
                abilityManager.cycle(p);
            } else {
                abilityManager.cast(p);
            }
            return;
        }

        if (itemManager.isFinger(hand)) {
            // Blocks normal eating of the finger
            event.setCancelled(true);
            if (!p.isSneaking()) {
                p.sendMessage(ChatColor.GRAY + "Shift + right-click at full hunger to use this finger.");
                return;
            }
            if (p.getFoodLevel() < 20) {
                p.sendMessage(ChatColor.RED + "Your hunger must be full to use this.");
                return;
            }
            consumeOne(p);
            useFinger(p);
        }
    }

    // F (swap hands) cycles the variant of the current ability while the Netherstar is in either hand.
    // The swap itself is always cancelled, so the Netherstar never ends up in the off hand.
    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent event) {
        ItemStack star = null;
        if (itemManager.isCharacterItem(event.getMainHandItem())) {
            star = event.getMainHandItem();
        } else if (itemManager.isCharacterItem(event.getOffHandItem())) {
            star = event.getOffHandItem();
        }
        if (star == null) {
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        if (itemManager.isOwnedBy(star, p)) {
            abilityManager.cycleVariant(p);
        }
    }

    @EventHandler
    public void onConsume(PlayerItemConsumeEvent event) {
        if (itemManager.isFinger(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (itemManager.isCharacterItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + "Your Netherstar can't be dropped.");
        }
    }

    // Keeps the Netherstar out of the death drops. Character, level, and energy stay.
    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(itemManager::isCharacterItem);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        final Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> giveCharacterItem(p), 2L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        dataManager.save();
    }

    private void consumeOne(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getAmount() <= 1) {
            p.getInventory().setItemInMainHand(null);
        } else {
            hand.setAmount(hand.getAmount() - 1);
            p.getInventory().setItemInMainHand(hand);
        }
    }

    // Full hunger: 50% chance to unlock Sukuna, 50% chance of a curse.
    // Already unlocked: a small Strength buff.
    private void useFinger(Player p) {
        PlayerData pd = dataManager.get(p);
        if (pd.isUnlocked("sukuna")) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.INCREASE_DAMAGE, 20 * 60, 0));
            p.sendMessage(ChatColor.DARK_RED + "Sukuna's power stirs. Strength for 1 minute.");
            return;
        }
        double chance = getConfig().getDouble("unlocks.sukuna-finger-unlock-chance", 0.5);
        if (random.nextDouble() < chance) {
            pd.setUnlocked("sukuna", true);
            p.sendMessage(ChatColor.DARK_RED + "You unlocked " + ItemManager.characterName("sukuna") + "!");
        } else {
            p.addPotionEffect(new PotionEffect(PotionEffectType.CONFUSION, 20 * 15, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 20 * 30, 0));
            p.sendMessage(ChatColor.DARK_RED + "The curse hits you. Nausea and weakness.");
        }
    }
}