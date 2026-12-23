package com.github.vanes430.capturetheflag.config;

import com.github.vanes430.eventcore.config.EventConfigParsers;
import com.github.vanes430.eventcore.effects.FireworksConfig;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.nio.file.Path;

/**
 * Typed configuration values for Capture The Flag.
 */
public final class CtfSettings {

    public record Sounds(
            Sound start,
            Sound flagSpawn,
            Sound captureTick,
            Sound captureWin,
            Sound captureContested,
            Sound eliminated,
            Sound revived,
            Sound win,
            Sound lose) {
    }

    private final int minimumPlayers;
    private final int teamSize;
    private final String worldName;
    private final Path templateFolder;
    private final double arenaCenterX;
    private final double arenaCenterZ;
    private final double borderSize;
    private final int borderWarningDistance;
    private final int borderWarningTimeSeconds;
    private final int spawnMinY;
    private final int spawnMaxY;
    private final double flagX;
    private final double flagY;
    private final double flagZ;
    private final double flagWidth;
    private final double flagLength;
    private final double flagHeight;
    private final int flagCaptureSeconds;
    private final int flagSessions;
    private final int flagSpawnDelaySeconds;
    private final long flagAnimationIntervalTicks;
    private final int respawnLives;
    private final int respawnCountdownSeconds;
    private final int respawnInvulnerabilitySeconds;
    private final boolean tabEnabled;
    private final boolean tabScoreboardEnabled;
    private final Sounds sounds;
    private final FireworksConfig fireworks;

    private CtfSettings(final FileConfiguration config) {
        this.minimumPlayers = Math.max(1, config.getInt("minimum-players", 3));
        this.teamSize = Math.max(1, config.getInt("team-size", 3));
        this.worldName = config.getString("world.name", "ctf_arena");
        this.templateFolder = Path.of(config.getString("arena.template-folder",
                "plugins/CaptureTheFlag/arena-template"));
        this.arenaCenterX = config.getDouble("arena.center-x", 0.0);
        this.arenaCenterZ = config.getDouble("arena.center-z", 0.0);
        this.borderSize = Math.max(20.0, config.getDouble("arena.border-size", 250.0));
        this.borderWarningDistance = Math.max(0, config.getInt("arena.border-warning-distance", 5));
        this.borderWarningTimeSeconds = Math.max(0, config.getInt("arena.border-warning-time-seconds", 10));
        this.spawnMinY = config.getInt("arena.spawn-min-y", 50);
        this.spawnMaxY = Math.max(this.spawnMinY, config.getInt("arena.spawn-max-y", 120));
        this.flagX = config.getDouble("flag.x", 0.0);
        this.flagY = config.getDouble("flag.y", 65.0);
        this.flagZ = config.getDouble("flag.z", 0.0);
        this.flagWidth = Math.max(1.0, config.getDouble("flag.width", 3.0));
        this.flagLength = Math.max(1.0, config.getDouble("flag.length", 3.0));
        this.flagHeight = Math.max(1.0, config.getDouble("flag.height", 4.0));
        this.flagCaptureSeconds = Math.max(1, config.getInt("flag.capture-seconds", 15));
        this.flagSessions = Math.max(1, config.getInt("flag.sessions", 3));
        this.flagSpawnDelaySeconds = Math.max(1, config.getInt("flag.spawn-delay-seconds", 60));
        this.flagAnimationIntervalTicks = Math.max(5L, config.getLong("flag.animation-interval-ticks", 40L));
        this.respawnLives = Math.max(0, config.getInt("respawn.lives", 2));
        this.respawnCountdownSeconds = Math.max(1, config.getInt("respawn.countdown-seconds", 3));
        this.respawnInvulnerabilitySeconds = Math.max(0, config.getInt("respawn.invulnerability-seconds", 3));
        this.tabEnabled = config.getBoolean("tab.enabled", true);
        this.tabScoreboardEnabled = config.getBoolean("tab.scoreboard-enabled", true);
        this.sounds = new Sounds(
                EventConfigParsers.parseSound(config, "sounds.start", Sound.ENTITY_PLAYER_LEVELUP, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.flag-spawn", Sound.ENTITY_WITHER_SPAWN, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.capture-tick", Sound.BLOCK_NOTE_BLOCK_PLING, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.capture-win", Sound.UI_TOAST_CHALLENGE_COMPLETE, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.capture-contested", Sound.BLOCK_NOTE_BLOCK_BASS, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.eliminated", Sound.ENTITY_WITHER_HURT, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.revived", Sound.ITEM_TOTEM_USE, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.win", Sound.UI_TOAST_CHALLENGE_COMPLETE, msg -> {}, "CTF"),
                EventConfigParsers.parseSound(config, "sounds.lose", Sound.ENTITY_WITHER_DEATH, msg -> {}, "CTF"));
        this.fireworks = EventConfigParsers.parseFireworks(config);
    }

    public static CtfSettings from(final FileConfiguration config) {
        return new CtfSettings(config);
    }

    public int getMinimumPlayers() { return minimumPlayers; }
    public int getTeamSize() { return teamSize; }
    public String getWorldName() { return worldName; }
    public Path getTemplateFolder() { return templateFolder; }
    public double getArenaCenterX() { return arenaCenterX; }
    public double getArenaCenterZ() { return arenaCenterZ; }
    public double getBorderSize() { return borderSize; }
    public int getBorderWarningDistance() { return borderWarningDistance; }
    public int getBorderWarningTimeSeconds() { return borderWarningTimeSeconds; }
    public int getSpawnMinY() { return spawnMinY; }
    public int getSpawnMaxY() { return spawnMaxY; }
    public double getFlagX() { return flagX; }
    public double getFlagY() { return flagY; }
    public double getFlagZ() { return flagZ; }
    public double getFlagWidth() { return flagWidth; }
    public double getFlagLength() { return flagLength; }
    public double getFlagHeight() { return flagHeight; }
    public int getFlagCaptureSeconds() { return flagCaptureSeconds; }
    public int getFlagSessions() { return flagSessions; }
    public int getFlagSpawnDelaySeconds() { return flagSpawnDelaySeconds; }
    public long getFlagAnimationIntervalTicks() { return flagAnimationIntervalTicks; }
    public int getRespawnLives() { return respawnLives; }
    public int getRespawnCountdownSeconds() { return respawnCountdownSeconds; }
    public int getRespawnInvulnerabilitySeconds() { return respawnInvulnerabilitySeconds; }
    public boolean isTabEnabled() { return tabEnabled; }
    public boolean isTabScoreboardEnabled() { return tabScoreboardEnabled; }
    public Sounds getSounds() { return sounds; }
    public FireworksConfig getFireworks() { return fireworks; }
}
