package com.github.vanes430.eventcore.ui;

import org.bukkit.boss.BarColor;
import com.github.vanes430.eventcore.EventCore;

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

    public BarColor getBukkitColor() {
        return bukkitColor;
    }
}
