package com.github.vanes430.pvpbattleground;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.eventcore.combat.EventStarterKitItem;
import com.github.vanes430.eventcore.command.EventSubcommand;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.world.WorldKind;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import com.github.vanes430.pvpbattleground.arena.PvPBattlegroundArenaService;
import com.github.vanes430.pvpbattleground.listener.PvPBattlegroundListener;
import com.github.vanes430.pvpbattleground.ui.PvPBattlegroundScoreboardService;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;
import com.github.vanes430.pvpbattleground.spectator.PvPBattlegroundSpectatorCommandService;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeamCommandService;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeamService;

/** Plugin minigame PvPBattleground. Semua akses server lewat EventCore. */
public final class PvPBattleGroundPlugin extends JavaPlugin {

    private static final String ARENA_SHAPE = "square";
    private static final String ARENA_PATTERN = "region";

    private static PvPBattleGroundPlugin instance;

    private MessageFile messages;
    private FileConfiguration configuration;
    private PvPBattlegroundSettings settings;
    private PvPBattlegroundArenaService arenaService;
    private PvPBattlegroundTeamService teamService;
    private PvPBattlegroundSession session;
    private int arenaCenterX;
    private int arenaCenterZ;
    private int locationQueueTargetSize;
    private int formedTeamCount;
    private final AtomicInteger preparationGeneration = new AtomicInteger();
    private final Set<CompletableFuture<?>> pendingWhenMain = ConcurrentHashMap.newKeySet();

    @Override
    public void onEnable() {
        instance = this;
        loadMessages();
        loadConfiguration();
        this.arenaService = new PvPBattlegroundArenaService(this);
        this.teamService = new PvPBattlegroundTeamService(this);
        if (!EventCore.registerPlaceholderExpansion(this,
                PvPBattlegroundScoreboardService.createTeamLineExpansion())) {
            getLogger().warning("Gagal mendaftarkan placeholder baris tim scoreboard.");
        }
        if (settings.isSpectatorRequireFloodgate()
                && !PvPBattlegroundSession.isFloodgateAvailable()) {
            getLogger().warning("Floodgate tidak terdeteksi — fitur /event spectator dinonaktifkan.");
        }
        registerEventHooks();
        registerTeamCommand();
        registerSpectatorCommand();
        getServer().getPluginManager().registerEvents(new PvPBattlegroundListener(this), this);
        messages.logInfo("enabled");
        messages.sendMessage(getServer().getConsoleSender(), "enabled");
    }

    @Override
    public void onDisable() {
        preparationGeneration.incrementAndGet();
        for (CompletableFuture<?> pending : pendingWhenMain) {
            pending.completeExceptionally(new CancellationException(
                    "Plugin PvPBattleground sudah nonaktif"));
        }
        pendingWhenMain.clear();
        if (session != null) {
            session.abort();
            session = null;
        }
        EventCore.clearTabBossBars();
        if (teamService != null) {
            teamService.reset();
        }
        EventCore.stopLocationQueue(getQueueKey());
        EventCore.setStartHandler(EventMinigame.PVPBATTLEGROUND, null);
        EventCore.setCountdownReadyCheck(EventMinigame.PVPBATTLEGROUND, null);
        EventCore.setStartedHandler(EventMinigame.PVPBATTLEGROUND, null);
        EventCore.setResetHandler(EventMinigame.PVPBATTLEGROUND, null);
        if (messages != null) {
            messages.logInfo("disabled");
        }
        messages = null;
        configuration = null;
        settings = null;
        arenaService = null;
        teamService = null;
        arenaCenterX = 0;
        arenaCenterZ = 0;
        locationQueueTargetSize = 0;
        formedTeamCount = 0;
        instance = null;
    }

    /** Muat plugins/PvPBattleGround/messages.yml (default disalin saat pertama kali). */
    private void loadMessages() {
        this.messages = EventCore.getMessages(this);
    }

    /** Muat plugins/PvPBattleGround/config.yml (default disalin saat pertama kali). */
    private void loadConfiguration() {
        EventCore.savePluginResource(this, "config.yml", false);
        this.configuration = EventCore.getPluginConfig(this);
        this.settings = PvPBattlegroundSettings.fromConfiguration(
                configuration, getLogger()::warning);
    }

    /** Kosongkan inventory lalu berikan starter kit dari config; armor langsung dipakai. */
    public void giveStarterKit(final Player player) {
        List<EventStarterKitItem> items = new ArrayList<>();
        for (PvPBattlegroundSettings.StarterKitItem item : settings.getStarterKit()) {
            items.add(new EventStarterKitItem(item.material(), item.amount()));
        }
        EventCore.giveStarterKit(player, items, true);
    }

    /**
     * Daftarkan hook EventCore: persiapan dunia/tim sebelum countdown, cek
     * kesiapan di angka 3, mulai sesi di 0, dan bersihkan saat reset.
     */
    private void registerEventHooks() {
        EventCore.setStartHandler(EventMinigame.PVPBATTLEGROUND, this::preparePvpBattlegroundWorld);
        EventCore.setCountdownReadyCheck(EventMinigame.PVPBATTLEGROUND, this::isArenaReady);
        EventCore.setStartedHandler(EventMinigame.PVPBATTLEGROUND, this::onEventStarted);
        EventCore.setResetHandler(EventMinigame.PVPBATTLEGROUND, this::onRegistrationReset);
        EventCore.setMinimumPlayers(EventMinigame.PVPBATTLEGROUND,
                settings.getMinimumPlayers());
    }

    /** Daftarkan subcommand {@code /event team ...} lewat EventCore. */
    private void registerTeamCommand() {
        PvPBattlegroundTeamCommandService teamCommandService =
                new PvPBattlegroundTeamCommandService(this, teamService);
        EventCore.registerEventSubcommand("team", EventSubcommand.of(
                null, teamCommandService::execute, teamCommandService::suggest));
    }

    /** Daftarkan subcommand {@code /event spectator [leave]} lewat EventCore. */
    private void registerSpectatorCommand() {
        PvPBattlegroundSpectatorCommandService spectatorCommandService =
                new PvPBattlegroundSpectatorCommandService(this);
        EventCore.registerEventSubcommand("spectator", EventSubcommand.of(
                null, spectatorCommandService::execute, spectatorCommandService::suggest,
                ctx -> !settings.isSpectatorRequireFloodgate()
                        || PvPBattlegroundSession.isFloodgateAvailable()));
    }


    /** Siap lanjut dari angka 3: Chunky selesai dan pool lokasi (per tim) penuh. */
    private boolean isArenaReady() {
        String worldName = settings.getWorldName();
        if (EventCore.getLoadedWorld(worldName) == null) {
            return false;
        }
        if (EventCore.isChunkGenerationRunning(worldName)) {
            return false;
        }
        return EventCore.getLocationQueueSize(getQueueKey()) >= locationQueueTargetSize;
    }

    /** Countdown mencapai 0: buat sesi dan teleport peserta langsung ke arena. */
    private void onEventStarted() {
        World world = EventCore.getLoadedWorld(settings.getWorldName());
        if (world == null) {
            getLogger().warning("Dunia PvPBattleground '" + settings.getWorldName()
                    + "' tidak termuat — sesi tidak bisa dimulai.");
            return;
        }
        List<Player> players = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (EventCore.isPlayerRegistered(player)) {
                players.add(player);
            }
        }
        this.session = new PvPBattlegroundSession(this, settings, arenaService, world,
                arenaCenterX, arenaCenterZ);
        this.session.start(players);
    }

    /** Reset pendaftaran: batalkan sesi berjalan dan kosongkan tim. */
    private void onRegistrationReset() {
        preparationGeneration.incrementAndGet();
        if (session != null) {
            session.abort();
            session = null;
        }
        if (teamService != null) {
            teamService.reset();
        }
        locationQueueTargetSize = 0;
        formedTeamCount = 0;
    }

    /**
     * Persiapan mulai: bentuk tim final (auto-fill tim belum penuh + tim acak),
     * buat ulang dunia, pilih pusat arena acak, atur border awal, mulai
     * pre-generasi Chunky, dan mulai antrean lokasi dengan ukuran pool
     * berdasarkan total tim.
     */
    private CompletableFuture<Void> preparePvpBattlegroundWorld() {
        final int generation = preparationGeneration.incrementAndGet();
        final PvPBattlegroundSettings currentSettings = settings;
        final String worldName = currentSettings.getWorldName();

        List<Player> onlineRegistered = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (EventCore.isPlayerRegistered(player)) {
                onlineRegistered.add(player);
            }
        }
        List<PvPBattlegroundTeam> teams = teamService.formTeams(onlineRegistered);
        this.formedTeamCount = teams.size();
        if (formedTeamCount <= 0) {
            teamService.unlock();
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Tidak ada tim PvPBattleground yang terbentuk"));
        }

        CompletableFuture<Void> preparation = whenMain(
                EventCore.deleteWorld(worldName)).thenCompose(deleted -> {
            if (isStale(generation)) {
                return stalePreparation();
            }
            if (!deleted) {
                return CompletableFuture.<Void>failedFuture(new IllegalStateException(
                        "Tidak bisa menghapus dunia lama '" + worldName + "'"));
            }
            return whenMain(EventCore.createWorld(worldName, WorldKind.NORMAL))
                    .thenCompose(created -> prepareArenaAfterCreate(
                            generation, currentSettings, worldName, teams));
        });
        return whenMain(preparation).whenComplete((ignored, error) -> {
            if (isStale(generation)) {
                return;
            }
            PvPBattlegroundTeamService currentTeamService = teamService;
            if (error != null && currentTeamService != null) {
                currentTeamService.unlock();
            }
        });
    }

    /** Lanjutkan persiapan di main thread setelah dunia selesai dibuat. */
    private CompletableFuture<Void> prepareArenaAfterCreate(
            final int generation, final PvPBattlegroundSettings currentSettings,
            final String worldName, final List<PvPBattlegroundTeam> teams) {
        if (isStale(generation)) {
            return stalePreparation();
        }
        World world = EventCore.getLoadedWorld(worldName);
        if (world == null) {
            return CompletableFuture.<Void>failedFuture(new IllegalStateException(
                    "Dunia '" + worldName + "' tidak termuat setelah dibuat"));
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        this.arenaCenterX = random.nextInt(currentSettings.getCenterMin(),
                currentSettings.getCenterMax() + 1);
        this.arenaCenterZ = random.nextInt(currentSettings.getCenterMin(),
                currentSettings.getCenterMax() + 1);
        arenaService.configureArenaWorld(world, arenaCenterX, arenaCenterZ);
        boolean chunkGenerationStarted = EventCore.startChunkGeneration(
                worldName, ARENA_SHAPE, arenaCenterX, arenaCenterZ,
                currentSettings.getArenaRadius(), currentSettings.getArenaRadius(),
                ARENA_PATTERN);
        if (!chunkGenerationStarted) {
            return CompletableFuture.<Void>failedFuture(new IllegalStateException(
                    "Tidak bisa memulai pre-generasi Chunky untuk '" + worldName + "'"));
        }
        if (isStale(generation)) {
            return stalePreparation();
        }
        int teamCount = teams.size();
        this.locationQueueTargetSize = teamCount;
        // Pool lokasi berdasarkan total tim: 1 lokasi spawn per tim.
        EventCore.startLocationQueue(getQueueKey(), worldName,
                arenaCenterX, arenaCenterZ,
                currentSettings.getArenaRadius(), currentSettings.getArenaRadius(),
                0, teamCount, 0, 0);
        messages.broadcast("world.created");
        return CompletableFuture.completedFuture(null);
    }

    /** Selesaikan {@code source} di main thread sebelum melanjutkan rantai. */
    private <T> CompletableFuture<T> whenMain(final CompletableFuture<T> source) {
        CompletableFuture<T> result = new CompletableFuture<>();
        source.whenComplete((value, error) -> {
            if (!isEnabled()) {
                result.completeExceptionally(new CancellationException(
                        "Plugin PvPBattleground sudah nonaktif"));
                return;
            }
            try {
                Bukkit.getScheduler().runTask(this, () -> {
                    if (error != null) {
                        result.completeExceptionally(error);
                    } else {
                        result.complete(value);
                    }
                });
            } catch (RuntimeException exception) {
                result.completeExceptionally(exception);
            }
        });
        pendingWhenMain.add(result);
        result.whenComplete((ignored, error) -> pendingWhenMain.remove(result));
        return result;
    }

    private boolean isStale(final int generation) {
        return generation != preparationGeneration.get();
    }

    /** Future gagal untuk persiapan yang sudah diusang-kan reset/disable. */
    private static CompletableFuture<Void> stalePreparation() {
        return CompletableFuture.failedFuture(new CancellationException(
                "Persiapan PvPBattleground sudah usang"));
    }

    public static PvPBattleGroundPlugin getInstance() {
        return instance;
    }

    /** Kunci antrean lokasi EventCore untuk PvPBattleground. */
    public String getQueueKey() {
        return EventMinigame.PVPBATTLEGROUND.getCommandName();
    }

    public MessageFile getMessages() {
        return messages;
    }

    public FileConfiguration getConfiguration() {
        return configuration;
    }

    public PvPBattlegroundSettings getSettings() {
        return settings;
    }

    public PvPBattlegroundArenaService getArenaService() {
        return arenaService;
    }

    public PvPBattlegroundTeamService getTeamService() {
        return teamService;
    }

    public PvPBattlegroundSession getSession() {
        return session;
    }
}
