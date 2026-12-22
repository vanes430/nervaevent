package com.github.vanes430.eventcore;

import org.bukkit.boss.BarColor;

/** Colors available for EventCore boss bars (mirrors Bukkit's BarColor). */
public enum BossBarColor {

    PINK(BarColor.PINK),
    BLUE(BarColor.BLUE),
    RED(BarColor.RED),
    GREEN(BarColor.GREEN),
    YELLOW(BarColor.YELLOW),
    PURPLE(BarColor.PURPLE),
    WHITE(BarColor.WHITE);

    private final BarColor bukkitColor;

    BossBarColor(final BarColor bukkitColor) {
        this.bukkitColor = bukkitColor;
    }

    BarColor getBukkitColor() {
        return bukkitColor;
    }
}
