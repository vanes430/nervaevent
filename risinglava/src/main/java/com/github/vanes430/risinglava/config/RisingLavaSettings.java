package com.github.vanes430.risinglava.config;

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

/** Parsed RisingLava {@code config.yml} values (all tunables in one place). */
public final class RisingLavaSettings {

    private static final List<StarterKitItem> DEFAULT_STARTER_KIT = List.of(
            new StarterKitItem(Material.OAK_PLANKS, 64),
            new StarterKitItem(Material.BREAD, 64),
            new StarterKitItem(Material.WOODEN_SWORD, 1),
            new StarterKitItem(Material.WOODEN_PICKAXE, 1),
            new StarterKitItem(Material.WOODEN_AXE, 1),
            new StarterKitItem(Material.WOODEN_SHOVEL, 1));

    public record StarterKitItem(Material material, int amount) {
    }

    /** Sound effects for every RisingLava game event. */
    public record Sounds(Sound phase1Start, Sound phase1Warning, Sound phase1Countdown,
                        Sound phase2Start, Sound lavaCountdown, Sound lavaRise,
                        Sound borderCountdown, Sound borderShrink, Sound eliminated,
                        Sound revived, Sound win, Sound lose) {
    }

    /** Pengaturan pesta kembang api di lobi saat pemenang ditentukan. */
    public record Fireworks(boolean enabled, long durationSeconds, long intervalTicks,
                            int countPerSpawn, double radius, int minPower, int maxPower) {
    }

    /** Pengaturan tampilan juara 1/2/3 di action bar (bawah layar) setelah menang. */
    public record WinnerDisplay(boolean enabled, long durationSeconds, long intervalTicks) {
    }

    /** Pengaturan efek kosmetik/informasional (partikel, cuaca, angka damage). */
    public record Effects(boolean ambientParticles, boolean borderParticles,
                          double particleDensity, boolean eliminationEffects,
                          boolean killfeed, boolean damageNumbers, boolean liveScoreboard,
                          boolean storm, boolean fog) {
    }

    /** TAB integration settings for the scoreboard and bossbar. */
    public record Tab(boolean enabled, boolean scoreboardEnabled, boolean bossbarEnabled) {
    }

    private final String worldName;
    private final int minimumPlayers;
    private final List<StarterKitItem> starterKit;
    private final int centerMin;
    private final int centerMax;
    private final double arenaRadius;
    private final int phase1Seconds;
    private final int transitionSeconds;
    private final int respawnCountdownSeconds;
    private final int respawnInvulnerabilitySeconds;
    private final double borderInitialSize;
    private final double borderFinalSize;
    private final long borderShrinkSeconds;
    private final int borderWarningDistance;
    private final int borderWarningTimeSeconds;
    private final long lavaRiseSeconds;
    private final int lavaMaxY;
    private final boolean lavaSuddenDeathEnabled;
    private final long lavaSuddenDeathGraceSeconds;
    private final int lavaStartOffsetBelowPool;
    private final int stageSeconds;
    private final double lavaDamage;
    private final long lavaDamageIntervalTicks;
    private final double borderDamage;
    private final long borderDamageIntervalTicks;
    private final int hasteAmplifier;
    private final int hasteDurationTicks;
    private final long hasteRenewTicks;
    private final int furnaceTotalCookTimeTicks;
    private final BossBarColor bossBarPhase1Color;
    private final BossBarColor bossBarPhase2Color;
    private final Sounds sounds;
    private final Fireworks fireworks;
    private final WinnerDisplay winnerDisplay;
    private final Effects effects;
    private final Tab tab;

    private RisingLavaSettings(final String worldName, final int minimumPlayers,
                               final List<StarterKitItem> starterKit,
                               final int centerMin, final int centerMax, final double arenaRadius,
                               final int phase1Seconds, final int transitionSeconds,
                               final int respawnCountdownSeconds,
                               final int respawnInvulnerabilitySeconds,
                               final double borderInitialSize, final double borderFinalSize,
                               final long borderShrinkSeconds, final int borderWarningDistance,
                               final int borderWarningTimeSeconds,
                               final long lavaRiseSeconds, final int lavaMaxY,
                               final boolean lavaSuddenDeathEnabled,
                               final long lavaSuddenDeathGraceSeconds,
                               final int lavaStartOffsetBelowPool, final int stageSeconds,
                               final double lavaDamage,
                               final long lavaDamageIntervalTicks,
                               final double borderDamage, final long borderDamageIntervalTicks,
                               final int hasteAmplifier, final int hasteDurationTicks,
                               final long hasteRenewTicks, final int furnaceTotalCookTimeTicks,
                               final BossBarColor bossBarPhase1Color,
                               final BossBarColor bossBarPhase2Color,
                               final Sounds sounds,
                               final Fireworks fireworks,
                               final WinnerDisplay winnerDisplay,
                               final Effects effects,
                               final Tab tab) {
        this.worldName = worldName;
        this.minimumPlayers = minimumPlayers;
        this.starterKit = starterKit;
        this.centerMin = centerMin;
        this.centerMax = centerMax;
        this.arenaRadius = arenaRadius;
        this.phase1Seconds = phase1Seconds;
        this.transitionSeconds = transitionSeconds;
        this.respawnCountdownSeconds = respawnCountdownSeconds;
        this.respawnInvulnerabilitySeconds = respawnInvulnerabilitySeconds;
        this.borderInitialSize = borderInitialSize;
        this.borderFinalSize = borderFinalSize;
        this.borderShrinkSeconds = borderShrinkSeconds;
        this.borderWarningDistance = borderWarningDistance;
        this.borderWarningTimeSeconds = borderWarningTimeSeconds;
        this.lavaRiseSeconds = lavaRiseSeconds;
        this.lavaMaxY = lavaMaxY;
        this.lavaSuddenDeathEnabled = lavaSuddenDeathEnabled;
        this.lavaSuddenDeathGraceSeconds = lavaSuddenDeathGraceSeconds;
        this.lavaStartOffsetBelowPool = lavaStartOffsetBelowPool;
        this.stageSeconds = stageSeconds;
        this.lavaDamage = lavaDamage;
        this.lavaDamageIntervalTicks = lavaDamageIntervalTicks;
        this.borderDamage = borderDamage;
        this.borderDamageIntervalTicks = borderDamageIntervalTicks;
        this.hasteAmplifier = hasteAmplifier;
        this.hasteDurationTicks = hasteDurationTicks;
        this.hasteRenewTicks = hasteRenewTicks;
        this.furnaceTotalCookTimeTicks = furnaceTotalCookTimeTicks;
        this.bossBarPhase1Color = bossBarPhase1Color;
        this.bossBarPhase2Color = bossBarPhase2Color;
        this.sounds = sounds;
        this.fireworks = fireworks;
        this.winnerDisplay = winnerDisplay;
        this.effects = effects;
        this.tab = tab;
    }

    /** Parse every setting from the plugin's config.yml (missing keys fall back to defaults). */
    public static RisingLavaSettings fromConfiguration(final FileConfiguration configuration,
                                                       final Consumer<String> warningLogger) {
        String worldName = configuration.getString("world.name", "risinglava");
        int minimumPlayers = Math.max(1, configuration.getInt("minimum-players", 3));
        List<StarterKitItem> starterKit = parseStarterKit(configuration, warningLogger);

        int centerMin = configuration.getInt("arena.center-min", 2000);
        int centerMax = Math.max(centerMin, configuration.getInt("arena.center-max", 3000));

        BossBarColor bossBarPhase1Color = parseBossBarColor(
                configuration.getString("bossbar.phase1-color"), BossBarColor.YELLOW,
                "bossbar.phase1-color", warningLogger);
        BossBarColor bossBarPhase2Color = parseBossBarColor(
                configuration.getString("bossbar.phase2-color"), BossBarColor.RED,
                "bossbar.phase2-color", warningLogger);
        Sounds sounds = parseSounds(configuration, warningLogger);

        return new RisingLavaSettings(
                worldName,
                minimumPlayers,
                starterKit,
                centerMin,
                centerMax,
                Math.max(1.0, configuration.getDouble("arena.radius", 300.0)),
                Math.max(0, configuration.getInt("game.phase1-seconds", 300)),
                Math.max(0, configuration.getInt("game.transition-seconds", 5)),
                Math.max(1, configuration.getInt("game.respawn-countdown-seconds", 3)),
                Math.max(0, configuration.getInt("game.respawn-invulnerability-seconds", 3)),
                Math.max(1.0, configuration.getDouble("arena.border-initial-size", 600.0)),
                Math.max(1.0, configuration.getDouble("arena.border-final-size", 100.0)),
                Math.max(0L, configuration.getLong("arena.border-shrink-seconds", 600L)),
                Math.max(0, configuration.getInt("arena.border-warning-distance", 5)),
                Math.max(0, configuration.getInt("arena.border-warning-time-seconds", 15)),
                Math.max(0L, configuration.getLong("lava.rise-seconds", 600L)),
                configuration.getInt("lava.max-y", 200),
                configuration.getBoolean("lava.sudden-death.enabled", true),
                Math.max(0L, configuration.getLong("lava.sudden-death.grace-seconds", 30L)),
                Math.max(0, configuration.getInt("lava.start-offset-below-pool", 3)),
                Math.max(1, configuration.getInt("game.stage-seconds", 10)),
                Math.max(0.0, configuration.getDouble("lava.damage", 10.0)),
                Math.max(1L, configuration.getLong("lava.damage-interval-ticks", 20L)),
                Math.max(0.0, configuration.getDouble("border.damage", 10.0)),
                Math.max(1L, configuration.getLong("border.damage-interval-ticks", 20L)),
                Math.max(0, configuration.getInt("buffs.haste-amplifier", 1)),
                Math.max(1, configuration.getInt("buffs.haste-duration-ticks", 1200)),
                Math.max(1L, configuration.getLong("buffs.haste-renew-ticks", 800L)),
                Math.max(1, configuration.getInt("furnace.total-cook-time-ticks", 20)),
                bossBarPhase1Color,
                bossBarPhase2Color,
                sounds,
                parseFireworks(configuration),
                parseWinnerDisplay(configuration),
                parseEffects(configuration),
                parseTab(configuration));
    }

    private static Tab parseTab(final FileConfiguration configuration) {
        return new Tab(
                configuration.getBoolean("tab.enabled", true),
                configuration.getBoolean("tab.scoreboard-enabled", true),
                configuration.getBoolean("tab.bossbar-enabled", true));
    }

    private static Effects parseEffects(final FileConfiguration configuration) {
        return new Effects(
                configuration.getBoolean("effects.ambient-particles", true),
                configuration.getBoolean("effects.border-particles", true),
                Math.max(0.0, configuration.getDouble("effects.particle-density", 1.0)),
                configuration.getBoolean("effects.elimination-effects", true),
                configuration.getBoolean("effects.killfeed", true),
                configuration.getBoolean("effects.damage-numbers", true),
                configuration.getBoolean("effects.live-scoreboard", true),
                configuration.getBoolean("effects.storm", false),
                configuration.getBoolean("effects.fog", false));
    }

    private static WinnerDisplay parseWinnerDisplay(final FileConfiguration configuration) {
        return new WinnerDisplay(
                configuration.getBoolean("winner-display.enabled", true),
                Math.max(0L, configuration.getLong("winner-display.duration-seconds", 30L)),
                Math.max(1L, configuration.getLong("winner-display.interval-ticks", 20L)));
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
                parseSound(configuration, "sounds.phase1-start",
                        Sound.ENTITY_PLAYER_LEVELUP, warningLogger),
                parseSound(configuration, "sounds.phase1-warning",
                        Sound.ENTITY_EXPERIENCE_ORB_PICKUP, warningLogger),
                parseSound(configuration, "sounds.phase1-countdown",
                        Sound.UI_BUTTON_CLICK, warningLogger),
                parseSound(configuration, "sounds.phase2-start",
                        Sound.BLOCK_PORTAL_TRAVEL, warningLogger),
                parseSound(configuration, "sounds.lava-countdown",
                        Sound.BLOCK_FIRE_AMBIENT, warningLogger),
                parseSound(configuration, "sounds.lava-rise",
                        Sound.ENTITY_GENERIC_EXPLODE, warningLogger),
                parseSound(configuration, "sounds.border-countdown",
                        Sound.BLOCK_NOTE_BLOCK_BASS, warningLogger),
                parseSound(configuration, "sounds.border-shrink",
                        Sound.BLOCK_ANVIL_LAND, warningLogger),
                parseSound(configuration, "sounds.eliminated",
                        Sound.ENTITY_PLAYER_DEATH, warningLogger),
                parseSound(configuration, "sounds.revived",
                        Sound.ITEM_TOTEM_USE, warningLogger),
                parseSound(configuration, "sounds.win",
                        Sound.UI_TOAST_CHALLENGE_COMPLETE, warningLogger),
                parseSound(configuration, "sounds.lose",
                        Sound.ENTITY_WITHER_DEATH, warningLogger));
    }

    private static Sound parseSound(final FileConfiguration configuration, final String path,
                                    final Sound fallback, final Consumer<String> warningLogger) {
        return EventConfigParsers.parseSound(
                configuration, path, fallback, warningLogger, "Invalid sound");
    }

    private static BossBarColor parseBossBarColor(final String configured, final BossBarColor fallback,
                                                  final String path,
                                                  final Consumer<String> warningLogger) {
        return EventConfigParsers.parseBossBarColor(configured, fallback, path, warningLogger);
    }

    private static List<StarterKitItem> parseStarterKit(final FileConfiguration configuration,
                                                        final Consumer<String> warningLogger) {
        List<EventStarterKitItem> defaults = DEFAULT_STARTER_KIT.stream()
                .map(item -> new EventStarterKitItem(item.material(), item.amount()))
                .toList();
        List<EventStarterKitItem> parsed =
                EventConfigParsers.parseStarterKit(configuration, defaults, warningLogger);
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

    public List<StarterKitItem> getStarterKit() {
        return starterKit;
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

    public int getPhase1Seconds() {
        return phase1Seconds;
    }

    public int getTransitionSeconds() {
        return transitionSeconds;
    }

    public int getRespawnCountdownSeconds() {
        return respawnCountdownSeconds;
    }

    public int getRespawnInvulnerabilitySeconds() {
        return respawnInvulnerabilitySeconds;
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

    public int getBorderWarningDistance() {
        return borderWarningDistance;
    }

    public int getBorderWarningTimeSeconds() {
        return borderWarningTimeSeconds;
    }

    public long getLavaRiseSeconds() {
        return lavaRiseSeconds;
    }

    public int getLavaMaxY() {
        return lavaMaxY;
    }

    /** Apakah lava tetap naik setelah semua langkah Fase 2 selesai (sudden death). */
    public boolean isLavaSuddenDeathEnabled() {
        return lavaSuddenDeathEnabled;
    }

    /** Detik setelah semua langkah Fase 2 selesai sebelum pemenang diumumkan. */
    public long getLavaSuddenDeathGraceSeconds() {
        return lavaSuddenDeathGraceSeconds;
    }

    public int getLavaStartOffsetBelowPool() {
        return lavaStartOffsetBelowPool;
    }

    /** Seconds between lava/border stage steps during phase 2 (default 10). */
    public int getStageSeconds() {
        return stageSeconds;
    }

    public double getLavaDamage() {
        return lavaDamage;
    }

    public long getLavaDamageIntervalTicks() {
        return lavaDamageIntervalTicks;
    }

    public double getBorderDamage() {
        return borderDamage;
    }

    public long getBorderDamageIntervalTicks() {
        return borderDamageIntervalTicks;
    }

    public int getHasteAmplifier() {
        return hasteAmplifier;
    }

    public int getHasteDurationTicks() {
        return hasteDurationTicks;
    }

    public long getHasteRenewTicks() {
        return hasteRenewTicks;
    }

    public int getFurnaceTotalCookTimeTicks() {
        return furnaceTotalCookTimeTicks;
    }

    public BossBarColor getBossBarPhase1Color() {
        return bossBarPhase1Color;
    }

    public BossBarColor getBossBarPhase2Color() {
        return bossBarPhase2Color;
    }

    public Sounds getSounds() {
        return sounds;
    }

    public Fireworks getFireworks() {
        return fireworks;
    }

    public WinnerDisplay getWinnerDisplay() {
        return winnerDisplay;
    }

    public Effects getEffects() {
        return effects;
    }

    public Tab getTab() {
        return tab;
    }
}
