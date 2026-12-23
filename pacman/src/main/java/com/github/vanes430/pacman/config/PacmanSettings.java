package com.github.vanes430.pacman.config;

import com.github.vanes430.eventcore.config.EventConfigParsers;
import com.github.vanes430.eventcore.effects.FireworksConfig;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.nio.file.Path;

/**
 * Typed configuration values for the Pacman minigame.
 */
public final class PacmanSettings {

    public record Sounds(
            Sound start,
            Sound pickup,
            Sound eat,
            Sound eliminated,
            Sound revived,
            Sound win,
            Sound lose) {
    }

    private final int minimumPlayers;
    private final String worldName;
    private final Path templateFolder;
    private final double arenaCenterX;
    private final double arenaCenterZ;
    private final double borderSize;
    private final int borderWarningDistance;
    private final int borderWarningTimeSeconds;
    private final int spawnMinY;
    private final int spawnMaxY;
    private final double startMass;
    private final double minMass;
    private final double startSize;
    private final double minSize;
    private final double maxSize;
    private final int foodMinCount;
    private final int foodMaxCount;
    private final long foodRefillIntervalTicks;
    private final int foodRefillBatch;
    private final double foodPickupRadius;
    private final double foodMassPerPellet;
    private final int foodPointsPerPellet;
    private final double eatMinSizeRatio;
    private final double eatMassGainFraction;
    private final int eatScatterPellets;
    private final int respawnLives;
    private final int respawnCountdownSeconds;
    private final int respawnInvulnerabilitySeconds;
    private final double sprintDrainMassPerSecond;
    private final long sprintPelletDropIntervalTicks;
    private final long glowIntervalTicks;
    private final int glowTopCount;
    private final boolean tabEnabled;
    private final boolean tabScoreboardEnabled;
    private final Sounds sounds;
    private final FireworksConfig fireworks;

    private PacmanSettings(final FileConfiguration config) {
        this.minimumPlayers = Math.max(1, config.getInt("minimum-players", 3));
        this.worldName = config.getString("world.name", "pacman");
        this.templateFolder = Path.of(config.getString("arena.template-folder",
                "plugins/Pacman/arena-template"));
        this.arenaCenterX = config.getDouble("arena.center-x", 0.0);
        this.arenaCenterZ = config.getDouble("arena.center-z", 0.0);
        this.borderSize = Math.max(20.0, config.getDouble("arena.border-size", 200.0));
        this.borderWarningDistance = Math.max(0, config.getInt("arena.border-warning-distance", 5));
        this.borderWarningTimeSeconds = Math.max(0, config.getInt("arena.border-warning-time-seconds", 10));
        this.spawnMinY = config.getInt("arena.spawn-min-y", 59);
        this.spawnMaxY = Math.max(this.spawnMinY, config.getInt("arena.spawn-max-y", 66));
        this.startMass = Math.max(1.0, config.getDouble("size.start-mass", 100.0));
        this.minMass = Math.max(1.0, config.getDouble("size.min-mass", 60.0));
        this.startSize = Math.max(0.1, config.getDouble("size.start", 1.0));
        this.minSize = Math.max(0.1, config.getDouble("size.min", 0.6));
        this.maxSize = Math.max(this.startSize, config.getDouble("size.max", 3.0));
        this.foodMinCount = Math.max(1, config.getInt("food.min-count", 150));
        this.foodMaxCount = Math.max(this.foodMinCount, config.getInt("food.max-count", 300));
        this.foodRefillIntervalTicks = Math.max(1L, config.getLong("food.refill-interval-ticks", 40L));
        this.foodRefillBatch = Math.max(1, config.getInt("food.refill-batch", 15));
        this.foodPickupRadius = Math.max(0.5, config.getDouble("food.pickup-radius", 1.6));
        this.foodMassPerPellet = Math.max(0.0, config.getDouble("food.mass-per-pellet", 5.0));
        this.foodPointsPerPellet = Math.max(0, config.getInt("food.points-per-pellet", 1));
        this.eatMinSizeRatio = Math.max(1.0, config.getDouble("eat.min-size-ratio", 1.20));
        this.eatMassGainFraction = Math.max(0.0, config.getDouble("eat.mass-gain-fraction", 0.50));
        this.eatScatterPellets = Math.max(0, config.getInt("eat.scatter-pellets", 6));
        this.respawnLives = Math.max(0, config.getInt("respawn.lives", 2));
        this.respawnCountdownSeconds = Math.max(1, config.getInt("respawn.countdown-seconds", 3));
        this.respawnInvulnerabilitySeconds = Math.max(0, config.getInt("respawn.invulnerability-seconds", 3));
        this.sprintDrainMassPerSecond = Math.max(0.0, config.getDouble("sprint.drain-mass-per-second", 8.0));
        this.sprintPelletDropIntervalTicks = Math.max(1L, config.getLong("sprint.pellet-drop-interval-ticks", 10L));
        this.glowIntervalTicks = Math.max(1L, config.getLong("glow.interval-ticks", 15L));
        this.glowTopCount = Math.max(1, config.getInt("glow.top-count", 5));
        this.tabEnabled = config.getBoolean("tab.enabled", true);
        this.tabScoreboardEnabled = config.getBoolean("tab.scoreboard-enabled", true);
        this.sounds = new Sounds(
                EventConfigParsers.parseSound(config, "sounds.start", Sound.ENTITY_PLAYER_LEVELUP,
                        msg -> {}, "Pacman"),
                EventConfigParsers.parseSound(config, "sounds.pickup", Sound.ENTITY_ITEM_PICKUP,
                        msg -> {}, "Pacman"),
                EventConfigParsers.parseSound(config, "sounds.eat", Sound.ENTITY_GENERIC_EAT,
                        msg -> {}, "Pacman"),
                EventConfigParsers.parseSound(config, "sounds.eliminated", Sound.ENTITY_WITHER_HURT,
                        msg -> {}, "Pacman"),
                EventConfigParsers.parseSound(config, "sounds.revived", Sound.ITEM_TOTEM_USE,
                        msg -> {}, "Pacman"),
                EventConfigParsers.parseSound(config, "sounds.win", Sound.UI_TOAST_CHALLENGE_COMPLETE,
                        msg -> {}, "Pacman"),
                EventConfigParsers.parseSound(config, "sounds.lose", Sound.ENTITY_WITHER_DEATH,
                        msg -> {}, "Pacman"));
        this.fireworks = EventConfigParsers.parseFireworks(config);
    }

    public static PacmanSettings from(final FileConfiguration config) {
        return new PacmanSettings(config);
    }

    public int getMinimumPlayers() { return minimumPlayers; }
    public String getWorldName() { return worldName; }
    public Path getTemplateFolder() { return templateFolder; }
    public double getArenaCenterX() { return arenaCenterX; }
    public double getArenaCenterZ() { return arenaCenterZ; }
    public double getBorderSize() { return borderSize; }
    public int getBorderWarningDistance() { return borderWarningDistance; }
    public int getBorderWarningTimeSeconds() { return borderWarningTimeSeconds; }
    public int getSpawnMinY() { return spawnMinY; }
    public int getSpawnMaxY() { return spawnMaxY; }
    public double getStartMass() { return startMass; }
    public double getMinMass() { return minMass; }
    public double getStartSize() { return startSize; }
    public double getMinSize() { return minSize; }
    public double getMaxSize() { return maxSize; }
    public int getFoodMinCount() { return foodMinCount; }
    public int getFoodMaxCount() { return foodMaxCount; }
    public long getFoodRefillIntervalTicks() { return foodRefillIntervalTicks; }
    public int getFoodRefillBatch() { return foodRefillBatch; }
    public double getFoodPickupRadius() { return foodPickupRadius; }
    public double getFoodMassPerPellet() { return foodMassPerPellet; }
    public int getFoodPointsPerPellet() { return foodPointsPerPellet; }
    public double getEatMinSizeRatio() { return eatMinSizeRatio; }
    public double getEatMassGainFraction() { return eatMassGainFraction; }
    public int getEatScatterPellets() { return eatScatterPellets; }
    public int getRespawnLives() { return respawnLives; }
    public int getRespawnCountdownSeconds() { return respawnCountdownSeconds; }
    public int getRespawnInvulnerabilitySeconds() { return respawnInvulnerabilitySeconds; }
    public double getSprintDrainMassPerSecond() { return sprintDrainMassPerSecond; }
    public long getSprintPelletDropIntervalTicks() { return sprintPelletDropIntervalTicks; }
    public long getGlowIntervalTicks() { return glowIntervalTicks; }
    public int getGlowTopCount() { return glowTopCount; }
    public boolean isTabEnabled() { return tabEnabled; }
    public boolean isTabScoreboardEnabled() { return tabScoreboardEnabled; }
    public Sounds getSounds() { return sounds; }
    public FireworksConfig getFireworks() { return fireworks; }
}
