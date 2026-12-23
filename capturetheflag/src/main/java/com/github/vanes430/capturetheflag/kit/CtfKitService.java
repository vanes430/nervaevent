package com.github.vanes430.capturetheflag.kit;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

/**
 * Full-inventory Diamond PvP Kit (standard large-server kit) for Capture The Flag.
 */
public final class CtfKitService {

    private CtfKitService() {
    }

    public static void giveKit(final Player player) {
        if (player == null) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        inv.clear();
        player.setItemOnCursor(null);

        // Armor: Diamond Prot IV + Unbreaking III
        inv.setHelmet(enchant(new ItemStack(Material.DIAMOND_HELMET),
                Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 3));
        inv.setChestplate(enchant(new ItemStack(Material.DIAMOND_CHESTPLATE),
                Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 3));
        inv.setLeggings(enchant(new ItemStack(Material.DIAMOND_LEGGINGS),
                Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 3));
        inv.setBoots(enchant(new ItemStack(Material.DIAMOND_BOOTS),
                Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 3));

        // Offhand: Totem of Undying
        inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING, 1));

        // Hotbar (0..8)
        inv.setItem(0, enchant(new ItemStack(Material.DIAMOND_SWORD),
                Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        inv.setItem(1, enchant(new ItemStack(Material.DIAMOND_AXE),
                Enchantment.SHARPNESS, 5, Enchantment.EFFICIENCY, 5));
        ItemStack bow = new ItemStack(Material.BOW);
        bow.addUnsafeEnchantment(Enchantment.POWER, 5);
        bow.addUnsafeEnchantment(Enchantment.PUNCH, 2);
        bow.addUnsafeEnchantment(Enchantment.FLAME, 1);
        bow.addUnsafeEnchantment(Enchantment.INFINITY, 1);
        inv.setItem(2, bow);
        inv.setItem(3, new ItemStack(Material.GOLDEN_APPLE, 32));
        inv.setItem(4, new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 2));
        inv.setItem(5, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(6, new ItemStack(Material.COBWEB, 16));
        inv.setItem(7, new ItemStack(Material.WATER_BUCKET, 1));
        inv.setItem(8, new ItemStack(Material.GOLDEN_CARROT, 64));

        // Main inventory: Shield, Arrow, extra Totem, Obsidian, Splash/Drinkable Potions
        inv.setItem(9, enchant(new ItemStack(Material.SHIELD), Enchantment.UNBREAKING, 3));
        inv.setItem(10, new ItemStack(Material.ARROW, 1));
        inv.setItem(11, new ItemStack(Material.TOTEM_OF_UNDYING, 1));
        inv.setItem(12, new ItemStack(Material.OBSIDIAN, 32));
        inv.setItem(13, potion(Material.SPLASH_POTION, PotionType.STRONG_SWIFTNESS));
        inv.setItem(14, potion(Material.SPLASH_POTION, PotionType.STRONG_SWIFTNESS));
        inv.setItem(15, potion(Material.POTION, PotionType.STRONG_STRENGTH));
        inv.setItem(16, potion(Material.POTION, PotionType.STRONG_STRENGTH));
        inv.setItem(17, new ItemStack(Material.ENDER_PEARL, 16));

        inv.setItem(18, new ItemStack(Material.LADDER, 64));

        for (int slot = 19; slot <= 35; slot++) {
            inv.setItem(slot, potion(Material.SPLASH_POTION, PotionType.STRONG_HEALING));
        }
        player.updateInventory();
    }

    private static ItemStack enchant(final ItemStack item,
                                     final Enchantment e1, final int l1,
                                     final Enchantment e2, final int l2) {
        item.addUnsafeEnchantment(e1, l1);
        item.addUnsafeEnchantment(e2, l2);
        return item;
    }

    private static ItemStack enchant(final ItemStack item,
                                     final Enchantment e1, final int l1) {
        item.addUnsafeEnchantment(e1, l1);
        return item;
    }

    private static ItemStack potion(final Material material, final PotionType type) {
        ItemStack stack = new ItemStack(material, 1);
        if (stack.getItemMeta() instanceof PotionMeta meta) {
            meta.setBasePotionType(type);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
