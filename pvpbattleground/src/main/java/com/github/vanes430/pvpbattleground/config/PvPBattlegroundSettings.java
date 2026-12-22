package com.github.vanes430.pvpbattleground.config;

import com.github.vanes430.eventcore.ui.BossBarColor;
import com.github.vanes430.eventcore.config.EventConfigParsers;
import com.github.vanes430.eventcore.combat.EventStarterKitItem;
import com.github.vanes430.eventcore.effects.FireworksConfig;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Nilai {@code config.yml} PvPBattleground yang sudah di-parse di satu tempat. */
public final class PvPBattlegroundSettings {

    /** Satu item starter kit (material + jumlah). */
    public record StarterKitItem(Material material, int amount) {
    }

    /** Efek suara untuk kejadian permainan utama. */
    public record Sounds(Sound start, Sound kill, Sound eliminated, Sound respawned,
                        Sound borderCountdown, Sound borderShrink, Sound borderFinal,
                        Sound win, Sound lose) {
    }

    /** Pesta kembang api di lobi setelah pemenang ditentukan. */
    public record Fireworks(boolean enabled, long durationSeconds, long intervalTicks,
                            int countPerSpawn, double radius, int minPower, int maxPower) {
    }

    /** Pengaturan integrasi plugin TAB: scoreboard dan bossbar. */
    public record Tab(boolean enabled, boolean scoreboardEnabled, boolean bossbarEnabled) {
    }

    private final String worldName;
    private final int minimumPlayers;
    private final int teamSize;
    private final int teamMaxNameLength;
    private final List<StarterKitItem> starterKit;
    private final int respawnInvulnerabilitySeconds;
    private final boolean reviveEnabled;
    private final boolean reviveSpawnNearTeammate;
    private final int reviveSpawnRadius;
    private final boolean spectateEnabled;
    private final boolean spectatorEnabled;
    private final int spectatorMaxCount;
    private final boolean spectatorAllowFloodgate;
    private final boolean spectatorRequireFloodgate;
    private final int centerMin;
    private final int centerMax;
    private final double arenaRadius;
    private final double borderInitialSize;
    private final double borderFinalSize;
    private final long borderShrinkSeconds;
    private final int borderSteps;
    private final int borderWarningDistance;
    private final int borderWarningTimeSeconds;
    private final double borderDamage;
    private final long borderDamageIntervalTicks;
    private final BossBarColor bossBarBorderColor;
    private final boolean killfeed;
    private final boolean lightningOnKill;
    private final Sounds sounds;
    private final Fireworks fireworks;
    private final Tab tab;

    private PvPBattlegroundSettings(final String worldName, final int minimumPlayers,
                                    final int teamSize, final int teamMaxNameLength,
                                    final List<StarterKitItem> starterKit,
                                    final int respawnInvulnerabilitySeconds,
                                    final boolean reviveEnabled,
                                    final boolean reviveSpawnNearTeammate,
                                    final int reviveSpawnRadius,
                                    final boolean spectateEnabled,
                                    final boolean spectatorEnabled,
                                    final int spectatorMaxCount,
                                    final boolean spectatorAllowFloodgate,
                                    final boolean spectatorRequireFloodgate,
                                    final int centerMin, final int centerMax,
                                    final double arenaRadius,
                                    final double borderInitialSize, final double borderFinalSize,
                                    final long borderShrinkSeconds,
                                    final int borderSteps,
                                    final int borderWarningDistance,
                                    final int borderWarningTimeSeconds,
                                    final double borderDamage,
                                    final long borderDamageIntervalTicks,
                                    final BossBarColor bossBarBorderColor,
                                    final boolean killfeed,
                                    final boolean lightningOnKill,
                                    final Sounds sounds,
                                    final Fireworks fireworks,
                                    final Tab tab) {
        this.worldName = worldName;
        this.minimumPlayers = minimumPlayers;
        this.teamSize = teamSize;
        this.teamMaxNameLength = teamMaxNameLength;
        this.starterKit = starterKit;
        this.respawnInvulnerabilitySeconds = respawnInvulnerabilitySeconds;
        this.reviveEnabled = reviveEnabled;
        this.reviveSpawnNearTeammate = reviveSpawnNearTeammate;
        this.reviveSpawnRadius = reviveSpawnRadius;
        this.spectateEnabled = spectateEnabled;
        this.spectatorEnabled = spectatorEnabled;
        this.spectatorMaxCount = spectatorMaxCount;
        this.spectatorAllowFloodgate = spectatorAllowFloodgate;
        this.spectatorRequireFloodgate = spectatorRequireFloodgate;
        this.centerMin = centerMin;
        this.centerMax = centerMax;
        this.arenaRadius = arenaRadius;
        this.borderInitialSize = borderInitialSize;
        this.borderFinalSize = borderFinalSize;
        this.borderShrinkSeconds = borderShrinkSeconds;
        this.borderSteps = borderSteps;
        this.borderWarningDistance = borderWarningDistance;
        this.borderWarningTimeSeconds = borderWarningTimeSeconds;
        this.borderDamage = borderDamage;
        this.borderDamageIntervalTicks = borderDamageIntervalTicks;
        this.bossBarBorderColor = bossBarBorderColor;
        this.killfeed = killfeed;
        this.lightningOnKill = lightningOnKill;
        this.sounds = sounds;
        this.fireworks = fireworks;
        this.tab = tab;
    }

    /** Parse semua pengaturan dari config.yml (nilai hilang memakai default). */
    public static PvPBattlegroundSettings fromConfiguration(final FileConfiguration configuration,
                                                            final Consumer<String> warningLogger) {
        String worldName = configuration.getString("world.name", "pvpbattleground");
        int minimumPlayers = Math.max(1, configuration.getInt("minimum-players", 9));
        int teamSize = Math.max(1, configuration.getInt("team.size", 3));
        int teamMaxNameLength = Math.max(1, configuration.getInt("team.max-name-length", 16));
        List<StarterKitItem> starterKit = parseStarterKit(configuration, warningLogger);

        int centerMin = configuration.getInt("arena.center-min", 2000);
        int centerMax = Math.max(centerMin, configuration.getInt("arena.center-max", 3000));

        double borderInitialSize = Math.max(1.0,
                configuration.getDouble("arena.border-initial-size", 500.0));
        double borderFinalSize = Math.max(1.0,
                configuration.getDouble("arena.border-final-size", 50.0));
        if (borderFinalSize > borderInitialSize) {
            warningLogger.accept("arena.border-final-size lebih besar dari initial-size — "
                    + "memakai initial-size sebagai batas akhir.");
            borderFinalSize = borderInitialSize;
        }
        double configuredRadius = configuration.getDouble("arena.radius", borderInitialSize / 2.0);
        double arenaRadius = Math.max(1.0, Math.min(configuredRadius, borderInitialSize / 2.0));

        BossBarColor bossBarBorderColor = parseBossBarColor(
                configuration.getString("bossbar.border-color"), BossBarColor.GREEN,
                "bossbar.border-color", warningLogger);

        return new PvPBattlegroundSettings(
                worldName,
                minimumPlayers,
                teamSize,
                teamMaxNameLength,
                starterKit,
                Math.max(0, configuration.getInt("game.respawn-invulnerability-seconds", 3)),
                configuration.getBoolean("revive.enabled", true),
                configuration.getBoolean("revive.spawn-near-teammate", true),
                Math.max(1, Math.min(8,
                        configuration.getInt("revive.spawn-radius", 3))),
                configuration.getBoolean("spectate.enabled", true),
                configuration.getBoolean("spectator.enabled", true),
                Math.max(1, configuration.getInt("spectator.max-count", 10)),
                configuration.getBoolean("spectator.allow-floodgate", false),
                configuration.getBoolean("spectator.require-floodgate", true),
                centerMin,
                centerMax,
                arenaRadius,
                borderInitialSize,
                borderFinalSize,
                Math.max(0L, configuration.getLong("arena.border-shrink-seconds", 300L)),
                Math.max(1, configuration.getInt("arena.border-steps", 30)),
                Math.max(0, configuration.getInt("arena.border-warning-distance", 5)),
                Math.max(0, configuration.getInt("arena.border-warning-time-seconds", 15)),
                Math.max(0.0, configuration.getDouble("border.damage", 4.0)),
                Math.max(1L, configuration.getLong("border.damage-interval-ticks", 20L)),
                bossBarBorderColor,
                configuration.getBoolean("effects.killfeed", true),
                configuration.getBoolean("effects.lightning-on-kill", true),
                parseSounds(configuration, warningLogger),
                parseFireworks(configuration),
                parseTab(configuration));
    }

    private static Tab parseTab(final FileConfiguration configuration) {
        return new Tab(
                configuration.getBoolean("tab.enabled", true),
                configuration.getBoolean("tab.scoreboard-enabled", true),
                configuration.getBoolean("tab.bossbar-enabled", true));
    }

    private static Fireworks parseFireworks(final FileConfiguration configuration) {
        FireworksConfig parsed = EventConfigParsers.parseFireworks(configuration);
        return new Fireworks(
                parsed.enabled(),
                parsed.durationSeconds(),
                parsed.intervalTicks(),
                parsed.countPerSpawn(),
                parsed.radius(),
                parsed.minPower(),
                parsed.maxPower());
    }

    private static Sounds parseSounds(final FileConfiguration configuration,
                                      final Consumer<String> warningLogger) {
        return new Sounds(
                parseSound(configuration, "sounds.start",
                        Sound.ENTITY_PLAYER_LEVELUP, warningLogger),
                parseSound(configuration, "sounds.kill",
                        Sound.ENTITY_EXPERIENCE_ORB_PICKUP, warningLogger),
                parseSound(configuration, "sounds.eliminated",
                        Sound.ENTITY_ENDER_DRAGON_GROWL, warningLogger),
                parseSound(configuration, "sounds.respawned",
                        Sound.ITEM_TOTEM_USE, warningLogger),
                parseSound(configuration, "sounds.border-countdown",
                        Sound.BLOCK_NOTE_BLOCK_HAT, warningLogger),
                parseSound(configuration, "sounds.border-shrink",
                        Sound.BLOCK_BEACON_DEACTIVATE, warningLogger),
                parseSound(configuration, "sounds.border-final",
                        Sound.BLOCK_ANVIL_LAND, warningLogger),
                parseSound(configuration, "sounds.win",
                        Sound.UI_TOAST_CHALLENGE_COMPLETE, warningLogger),
                parseSound(configuration, "sounds.lose",
                        Sound.ENTITY_WITHER_DEATH, warningLogger));
    }

    private static Sound parseSound(final FileConfiguration configuration, final String path,
                                    final Sound fallback, final Consumer<String> warningLogger) {
        return EventConfigParsers.parseSound(
                configuration, path, fallback, warningLogger, "Sound tidak dikenal");
    }

    private static BossBarColor parseBossBarColor(final String configured, final BossBarColor fallback,
                                                  final String path,
                                                  final Consumer<String> warningLogger) {
        return EventConfigParsers.parseBossBarColor(configured, fallback, path, warningLogger);
    }

    private static List<StarterKitItem> parseStarterKit(final FileConfiguration configuration,
                                                        final Consumer<String> warningLogger) {
        List<EventStarterKitItem> parsed =
                EventConfigParsers.parseStarterKit(configuration, List.of(), warningLogger);
        List<StarterKitItem> items = new ArrayList<>(parsed.size());
        for (EventStarterKitItem item : parsed) {
            items.add(new StarterKitItem(item.material(), item.amount()));
        }
        return List.copyOf(items);
    }

    public String getWorldName() {
        return worldName;
    }

    public int getMinimumPlayers() {
        return minimumPlayers;
    }

    public int getTeamSize() {
        return teamSize;
    }

    public int getTeamMaxNameLength() {
        return teamMaxNameLength;
    }

    public List<StarterKitItem> getStarterKit() {
        return starterKit;
    }

    public int getRespawnInvulnerabilitySeconds() {
        return respawnInvulnerabilitySeconds;
    }

    public boolean isReviveEnabled() {
        return reviveEnabled;
    }

    public boolean isReviveSpawnNearTeammate() {
        return reviveSpawnNearTeammate;
    }

    public int getReviveSpawnRadius() {
        return reviveSpawnRadius;
    }

    public boolean isSpectateEnabled() {
        return spectateEnabled;
    }

    public boolean isSpectatorEnabled() {
        return spectatorEnabled;
    }

    public int getSpectatorMaxCount() {
        return spectatorMaxCount;
    }

    public boolean isSpectatorAllowFloodgate() {
        return spectatorAllowFloodgate;
    }

    public boolean isSpectatorRequireFloodgate() {
        return spectatorRequireFloodgate;
    }

    public int getCenterMin() {
        return centerMin;
    }

    public int getCenterMax() {
        return centerMax;
    }

    public double getArenaRadius() {
        return arenaRadius;
    }

    public double getBorderInitialSize() {
        return borderInitialSize;
    }

    public double getBorderFinalSize() {
        return borderFinalSize;
    }

    public long getBorderShrinkSeconds() {
        return borderShrinkSeconds;
    }

    public int getBorderSteps() {
        return borderSteps;
    }

    public int getBorderWarningDistance() {
        return borderWarningDistance;
    }

    public int getBorderWarningTimeSeconds() {
        return borderWarningTimeSeconds;
    }

    public double getBorderDamage() {
        return borderDamage;
    }

    public long getBorderDamageIntervalTicks() {
        return borderDamageIntervalTicks;
    }

    public BossBarColor getBossBarBorderColor() {
        return bossBarBorderColor;
    }

    public boolean isKillfeedEnabled() {
        return killfeed;
    }

    public boolean isLightningOnKillEnabled() {
        return lightningOnKill;
    }

    public Sounds getSounds() {
        return sounds;
    }

    public Fireworks getFireworks() {
        return fireworks;
    }

    public Tab getTab() {
        return tab;
    }
}
