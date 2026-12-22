package com.github.vanes430.eventcore.combat;

import org.bukkit.Material;

/**
 * One starter-kit item entry (material + stack amount) parsed from
 * {@code starter-kit.items} in a minigame plugin's {@code config.yml}.
 *
 * @param material item material
 * @param amount   item stack amount
 */
public record EventStarterKitItem(Material material, int amount) {
}
