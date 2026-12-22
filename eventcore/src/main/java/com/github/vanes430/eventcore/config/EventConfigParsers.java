package com.github.vanes430.eventcore.config;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import com.github.vanes430.eventcore.ui.BossBarColor;
import com.github.vanes430.eventcore.combat.EventStarterKitItem;
import com.github.vanes430.eventcore.effects.FireworksConfig;

/**
 * Shared configuration parsers used by minigame plugin settings classes so
 * sound, boss bar color, starter kit, and fireworks parsing behave identically
 * across plugins.
 */
public final class EventConfigParsers {

    private EventConfigParsers() {
    }

    /**
     * Parse a Bukkit {@link Sound} by configuration path, returning
     * {@code fallback} when the value is missing, blank, or invalid.
     *
     * @param configuration configuration to read from
     * @param path          configuration path for the sound key
     * @param fallback      sound returned when the configured value is invalid or absent
     * @param warningLogger warning message consumer for invalid values
     * @param warnPrefix    prefix used in the warning message
     * @return the parsed sound, or {@code fallback}
     */
    public static Sound parseSound(final FileConfiguration configuration,
                                   final String path,
                                   final Sound fallback,
                                   final Consumer<String> warningLogger,
                                   final String warnPrefix) {
        String configured = configuration.getString(path);
        if (configured == null || configured.isBlank()) {
            return fallback;
        }
        try {
            return Sound.valueOf(configured.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            if (warningLogger != null) {
                warningLogger.accept(warnPrefix + " '" + configured + "' untuk " + path);
            }
            return fallback;
        }
    }

    /**
     * Parse a {@link BossBarColor} from a configured string, returning
     * {@code fallback} when absent, blank, or invalid.
     *
     * @param configured    configured color value, may be {@code null}
     * @param fallback      color returned when the configured value is invalid or absent
     * @param path          configuration path for the boss bar color key
     * @param warningLogger warning message consumer for invalid values
     * @return the parsed color, or {@code fallback}
     */
    public static BossBarColor parseBossBarColor(final String configured,
                                                 final BossBarColor fallback,
                                                 final String path,
                                                 final Consumer<String> warningLogger) {
        if (configured == null || configured.isBlank()) {
            return fallback;
        }
        try {
            return BossBarColor.valueOf(configured.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            if (warningLogger != null) {
                warningLogger.accept("Warna bossbar tidak dikenal '" + configured
                        + "' untuk " + path);
            }
            return fallback;
        }
    }

    /**
     * Parse {@code starter-kit.items} into a list of {@link EventStarterKitItem}.
     * When the configuration does not contain {@code starter-kit.items}, the
     * supplied {@code defaults} list is returned unchanged.
     *
     * @param configuration configuration to read from
     * @param defaults      default starter kit used when the key is absent
     * @param warningLogger warning message consumer for unknown materials
     * @return immutable list of parsed starter kit items
     */
    public static List<EventStarterKitItem> parseStarterKit(
            final FileConfiguration configuration,
            final List<EventStarterKitItem> defaults,
            final Consumer<String> warningLogger) {
        if (!configuration.contains("starter-kit.items")) {
            return defaults == null ? List.of() : defaults;
        }
        List<Map<?, ?>> entries = configuration.getMapList("starter-kit.items");
        List<EventStarterKitItem> items = new ArrayList<>();
        for (Map<?, ?> entry : entries) {
            Object materialName = entry.get("material");
            if (materialName == null) {
                continue;
            }
            Material material = Material.matchMaterial(String.valueOf(materialName));
            if (material == null || !material.isItem()) {
                if (warningLogger != null) {
                    warningLogger.accept("Material starter-kit tidak dikenal: " + materialName);
                }
                continue;
            }
            int amount = entry.get("amount") instanceof Number number ? number.intValue() : 1;
            if (amount <= 0) {
                continue;
            }
            items.add(new EventStarterKitItem(
                    material, Math.min(amount, material.getMaxStackSize())));
        }
        return List.copyOf(items);
    }

    /**
     * Parse {@code fireworks.*} settings from a plugin's configuration.
     *
     * @param configuration configuration to read from
     * @return immutable parsed fireworks configuration
     */
    public static FireworksConfig parseFireworks(final FileConfiguration configuration) {
        return new FireworksConfig(
                configuration.getBoolean("fireworks.enabled", true),
                Math.max(0L, configuration.getLong("fireworks.duration-seconds", 30L)),
                Math.max(1L, configuration.getLong("fireworks.interval-ticks", 15L)),
                Math.max(1, configuration.getInt("fireworks.count-per-spawn", 2)),
                Math.max(0.0, configuration.getDouble("fireworks.radius", 6.0)),
                Math.max(0, configuration.getInt("fireworks.min-power", 1)),
                Math.max(0, configuration.getInt("fireworks.max-power", 2)));
    }
}
