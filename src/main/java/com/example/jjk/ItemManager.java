package com.example.jjk;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ItemManager {

    // First lore line of a character item: tag, character key, owner UUID
    public static final String CHAR_TAG = ChatColor.DARK_GRAY + "JJK:";
    public static final String FINGER_TAG = ChatColor.DARK_GRAY + "JJK-FINGER";

    public static String characterName(String key) {
        switch (key) {
            case "sukuna":
                return "Sukuna: Shrine";
            case "gojo":
                return "Gojo: Limitless";
            case "tenshadows":
                return "Ten Shadows: Shadow Summons";
            case "hakari":
                return "Hakari: Jackpot";
            default:
                return key;
        }
    }

    public ItemStack createCharacterItem(Player owner, String key) {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.AQUA + characterName(key));
        List<String> lore = new ArrayList<>();
        lore.add(CHAR_TAG + key + ":" + owner.getUniqueId());
        lore.add(ChatColor.GRAY + "Owner: " + owner.getName());
        lore.add(ChatColor.GRAY + "Right-click: use ability");
        lore.add(ChatColor.GRAY + "Shift + right-click: switch ability");
        lore.add(ChatColor.GRAY + "F: change variant");
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createFinger() {
        ItemStack item = new ItemStack(Material.ROTTEN_FLESH);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.RED + "Sukuna Finger");
        meta.setLore(Arrays.asList(FINGER_TAG, ChatColor.GRAY + "Shift + right-click at full hunger to use"));
        item.setItemMeta(meta);
        return item;
    }

    private String firstLore(ItemStack item) {
        if (item == null || !item.hasItemMeta() || !item.getItemMeta().hasLore()) {
            return "";
        }
        List<String> lore = item.getItemMeta().getLore();
        return lore.isEmpty() ? "" : lore.get(0);
    }

    public boolean isCharacterItem(ItemStack item) {
        return firstLore(item).startsWith(CHAR_TAG);
    }

    public boolean isFinger(ItemStack item) {
        if (item == null || !item.hasItemMeta() || !item.getItemMeta().hasLore()) {
            return false;
        }
        return item.getItemMeta().getLore().contains(FINGER_TAG);
    }

    private String payload(ItemStack item) {
        return firstLore(item).substring(CHAR_TAG.length());
    }

    public String characterKey(ItemStack item) {
        String s = payload(item);
        return s.substring(0, s.indexOf(':'));
    }

    public boolean isOwnedBy(ItemStack item, Player p) {
        if (!isCharacterItem(item)) {
            return false;
        }
        String s = payload(item);
        String owner = s.substring(s.indexOf(':') + 1);
        return owner.equals(p.getUniqueId().toString());
    }

    public void removeCharacterItems(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isCharacterItem(contents[i])) {
                contents[i] = null;
            }
        }
        inv.setContents(contents);
    }
}