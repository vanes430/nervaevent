package com.github.vanes430.pacman.size;

import com.github.vanes430.pacman.config.PacmanSettings;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks continuous Slither.io-style mass and maps it to {@link Attribute#SCALE}
 * using: {@code scale = clamp(0.6 + 0.4 * sqrt(mass / 100.0), minScale, maxScale)}.
 */
public final class PlayerSizeService {

    private final PacmanSettings settings;
    private final Map<UUID, Double> masses = new ConcurrentHashMap<>();

    public PlayerSizeService(final PacmanSettings settings) {
        this.settings = settings;
    }

    public void reset() {
        masses.clear();
    }

    public double getMass(final UUID uuid) {
        return masses.getOrDefault(uuid, settings.getStartMass());
    }

    public double getSize(final UUID uuid) {
        return massToScale(getMass(uuid));
    }

    public double setMass(final Player player, final double rawMass) {
        double clampedMass = Math.max(settings.getMinMass(), rawMass);
        masses.put(player.getUniqueId(), clampedMass);
        double scale = massToScale(clampedMass);
        applyScale(player, scale);
        return scale;
    }

    public double addMass(final Player player, final double deltaMass) {
        return setMass(player, getMass(player.getUniqueId()) + deltaMass);
    }

    public double resetSize(final Player player) {
        return setMass(player, settings.getStartMass());
    }

    public void restoreDefaultScale(final Player player) {
        masses.remove(player.getUniqueId());
        applyScale(player, 1.0);
    }

    public double massToScale(final double mass) {
        double raw = 0.6 + 0.4 * Math.sqrt(Math.max(0.0, mass) / 100.0);
        return Math.max(settings.getMinSize(), Math.min(settings.getMaxSize(), raw));
    }

    private static final double DEFAULT_ENTITY_INTERACTION_RANGE = 3.0;

    private static void applyScale(final Player player, final double scale) {
        if (player == null || !player.isOnline()) {
            return;
        }
        AttributeInstance attr = player.getAttribute(Attribute.SCALE);
        if (attr != null) {
            attr.setBaseValue(scale);
        }
        AttributeInstance reach = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        if (reach != null) {
            reach.setBaseValue(DEFAULT_ENTITY_INTERACTION_RANGE * scale);
        }
    }
}
