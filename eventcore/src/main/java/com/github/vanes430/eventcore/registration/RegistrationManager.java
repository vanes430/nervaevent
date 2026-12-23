package com.github.vanes430.eventcore.registration;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import com.github.vanes430.eventcore.ui.BossBarColor;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * Event registration state (memory only — lost on restart).
 * <p>
 * Only one minigame registration can be open at a time; opening another is
 * rejected until the current one is closed. Closing is manual: the boss bar
 * stays (permanent, {@code -1}) until {@link #closeRegistration()} removes it.
 * On close the scoreboard stays for registered players and is removed for
 * everyone else. All texts come from eventcore's {@code messages.yml}.
 */
public final class RegistrationManager {

    /** Result of a player trying to register. */
    public enum RegisterResult {
        SUCCESS,
        NOT_OPEN,
        ALREADY_REGISTERED
    }

    /** Result of an admin trying to start the event. */
    public enum StartResult {
        STARTED,
        ALREADY_STARTING,
        REGISTRATION_OPEN,
        NO_EVENT,
        NO_PLAYERS,
        NOT_ENOUGH_PLAYERS
    }

    private static final List<String> SCOREBOARD_LINE_KEYS = List.of(
            "registration.scoreboard.line-1",
            "registration.scoreboard.line-2");
    private static final int START_COUNTDOWN_SECONDS = 10;
    /** The countdown freezes at this number when the minigame is not ready yet. */
    private static final int COUNTDOWN_FREEZE_AT_SECONDS = 3;

    private final EventCorePlugin eventCorePlugin;
    private final Set<UUID> registeredPlayers = new LinkedHashSet<>();
    private final Map<EventMinigame, EventStartHandler> startHandlers =
            new EnumMap<>(EventMinigame.class);
    private final Map<EventMinigame, EventStartedHandler> startedHandlers =
            new EnumMap<>(EventMinigame.class);
    private final Map<EventMinigame, EventCountdownReadyCheck> countdownReadyChecks =
            new EnumMap<>(EventMinigame.class);
    private final Map<EventMinigame, Integer> minimumPlayers =
            new EnumMap<>(EventMinigame.class);
    private final Map<EventMinigame, EventResetHandler> resetHandlers =
            new EnumMap<>(EventMinigame.class);
    private final Map<EventMinigame, Supplier<String>> openValidators =
            new ConcurrentHashMap<>();
    private EventMinigame activeMinigame;
    private boolean open;
    private boolean starting;
    private int startGeneration;
    private BukkitTask countdownTask;

    public RegistrationManager(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
    }

    public boolean isOpen() {
        return open;
    }

    public boolean isStarting() {
        return starting;
    }

    /** Active (or last active) minigame, or null if registration never opened. */
    public EventMinigame getActiveMinigame() {
        return activeMinigame;
    }

    public int getRegisteredCount() {
        return registeredPlayers.size();
    }

    /** Number of registered players who are currently online. */
    public int getOnlineRegisteredPlayerCount() {
        int count = 0;
        for (UUID uuid : registeredPlayers) {
            if (Bukkit.getPlayer(uuid) != null) {
                count++;
            }
        }
        return count;
    }

    /**
     * Registered players who are offline are treated as not registered:
     * remove them from the registered set. Called at the very beginning of
     * {@link #startEvent()}.
     */
    private void pruneOfflineRegisteredPlayers() {
        registeredPlayers.removeIf(uuid -> Bukkit.getPlayer(uuid) == null);
    }

    public boolean isRegistered(final Player player) {
        return player != null && registeredPlayers.contains(player.getUniqueId());
    }

    public Set<UUID> getRegisteredPlayers() {
        return Collections.unmodifiableSet(registeredPlayers);
    }

    /** True when the minigame's plugin is installed on the server. */
    public boolean isMinigameInstalled(final EventMinigame minigame) {
        return minigame != null
                && Bukkit.getPluginManager().getPlugin(minigame.getDisplayName()) instanceof JavaPlugin;
    }

    /** Register (or clear with null) the minigame's start preparation hook. */
    public void setStartHandler(final EventMinigame minigame, final EventStartHandler handler) {
        if (minigame == null) {
            throw new IllegalArgumentException("minigame must not be null");
        }
        if (handler == null) {
            startHandlers.remove(minigame);
            return;
        }
        startHandlers.put(minigame, handler);
    }

    /** Register (or clear with null) the minigame's countdown ready check. */
    public void setCountdownReadyCheck(final EventMinigame minigame,
                                       final EventCountdownReadyCheck readyCheck) {
        if (minigame == null) {
            throw new IllegalArgumentException("minigame must not be null");
        }
        if (readyCheck == null) {
            countdownReadyChecks.remove(minigame);
            return;
        }
        countdownReadyChecks.put(minigame, readyCheck);
    }

    /** Set the minimum number of online registered players required to start a minigame. */
    public void setMinimumPlayers(final EventMinigame minigame, final int minimumPlayersRequired) {
        if (minigame == null) {
            throw new IllegalArgumentException("minigame must not be null");
        }
        if (minimumPlayersRequired < 0) {
            throw new IllegalArgumentException("minimumPlayers must not be negative");
        }
        minimumPlayers.put(minigame, minimumPlayersRequired);
    }

    /** Minimum online registered players required to start a minigame (0 when unset). */
    public int getMinimumPlayers(final EventMinigame minigame) {
        return minigame == null ? 0 : minimumPlayers.getOrDefault(minigame, 0);
    }

    /** Register (or clear with null) the minigame's reset hook (full registration reset). */
    public void setResetHandler(final EventMinigame minigame, final EventResetHandler handler) {
        if (minigame == null) {
            throw new IllegalArgumentException("minigame must not be null");
        }
        if (handler == null) {
            resetHandlers.remove(minigame);
            return;
        }
        resetHandlers.put(minigame, handler);
    }

    /** Register (or clear with null) the minigame's started hook (countdown reaches 0). */
    public void setStartedHandler(final EventMinigame minigame, final EventStartedHandler handler) {
        if (minigame == null) {
            throw new IllegalArgumentException("minigame must not be null");
        }
        if (handler == null) {
            startedHandlers.remove(minigame);
            return;
        }
        startedHandlers.put(minigame, handler);
    }

    /**
     * Register (or clear with null) the minigame's open validator. The
     * validator runs before registration opens and returns {@code null} when
     * the minigame may open, or an error message when it must not.
     */
    public void setOpenValidator(final EventMinigame minigame, final Supplier<String> validator) {
        if (minigame == null) {
            throw new IllegalArgumentException("minigame must not be null");
        }
        if (validator == null) {
            openValidators.remove(minigame);
            return;
        }
        openValidators.put(minigame, validator);
    }

    /**
     * Validate whether the minigame's registration may open.
     *
     * @return null when no validator is registered or it reports no error,
     *         otherwise the error message to show to the admin
     */
    public String validateOpen(final EventMinigame minigame) {
        if (minigame == null) {
            return null;
        }
        Supplier<String> validator = openValidators.get(minigame);
        if (validator == null) {
            return null;
        }
        String message = validator.get();
        if (message == null || message.isBlank()) {
            return null;
        }
        return message;
    }

    /**
     * Open registration for a minigame. Fails when another registration is
     * still open. Announces via chat + title + permanent boss bar + scoreboard.
     */
    public boolean openRegistration(final EventMinigame minigame) {
        if (minigame == null) {
            throw new IllegalArgumentException("minigame must not be null");
        }
        if (open) {
            return false;
        }
        this.activeMinigame = minigame;
        this.registeredPlayers.clear();
        this.open = true;
        announceOpen();
        return true;
    }

    /**
     * Close the currently open registration (manual). Removes the boss bar,
     * announces chat + title; the scoreboard stays for registered players and
     * is removed for everyone else.
     */
    public boolean closeRegistration() {
        if (!open) {
            return false;
        }
        this.open = false;
        announceClose();
        return true;
    }

    /** Register a player to the currently open event. */
    public RegisterResult registerPlayer(final Player player) {
        if (player == null) {
            throw new IllegalArgumentException("player must not be null");
        }
        if (!open) {
            return RegisterResult.NOT_OPEN;
        }
        if (!registeredPlayers.add(player.getUniqueId())) {
            return RegisterResult.ALREADY_REGISTERED;
        }
        return RegisterResult.SUCCESS;
    }

    /**
     * Start the event for registered players: the minigame's start handler
     * runs first (e.g. world creation), then a 10 second countdown shown in
     * the title to registered players only, then a chat + title announcement.
     * Rejected while registration is still open, when no event is registered,
     * when nobody registered, or while a start is already in progress.
     */
    public StartResult startEvent() {
        pruneOfflineRegisteredPlayers();
        if (starting) {
            return StartResult.ALREADY_STARTING;
        }
        if (open) {
            return StartResult.REGISTRATION_OPEN;
        }
        if (activeMinigame == null) {
            return StartResult.NO_EVENT;
        }
        if (registeredPlayers.isEmpty()) {
            return StartResult.NO_PLAYERS;
        }
        int minimumPlayersRequired = getMinimumPlayers(activeMinigame);
        if (minimumPlayersRequired > 1 && registeredPlayers.size() < minimumPlayersRequired) {
            return StartResult.NOT_ENOUGH_PLAYERS;
        }
        starting = true;
        final int generation = ++startGeneration;
        final EventMinigame startingMinigame = activeMinigame;
        EventStartHandler startHandler = startHandlers.get(startingMinigame);
        CompletableFuture<Void> preparation = startHandler == null
                ? CompletableFuture.completedFuture(null)
                : startHandler.onEventStart();
        preparation.whenComplete((ignored, error) ->
                eventCorePlugin.getServer().getScheduler().runTask(eventCorePlugin, () -> {
                    if (generation != startGeneration
                            || !starting
                            || activeMinigame != startingMinigame) {
                        return; // reset/new start/shutdown happened while preparing
                    }
                    if (error != null) {
                        starting = false;
                        eventCorePlugin.getLogger().warning("Event start preparation failed for "
                                + startingMinigame.getDisplayName() + ": " + error.getMessage());
                        EventCore.getMessages(eventCorePlugin).broadcast("registration.start.failed");
                        return;
                    }
                    startCountdown();
                }));
        return StartResult.STARTED;
    }

    /**
     * Reset registration like a freshly restarted server: cancels any running
     * countdown, clears the active minigame and registered players, closes
     * registration, removes the boss bar and removes the scoreboard from every
     * online player.
     */
    public void resetRegistration() {
        startGeneration++;
        if (countdownTask != null) {
            countdownTask.cancel();
            countdownTask = null;
        }
        starting = false;
        open = false;
        EventMinigame resettingMinigame = activeMinigame;
        if (resettingMinigame != null) {
            EventResetHandler resetHandler = resetHandlers.get(resettingMinigame);
            if (resetHandler != null) {
                try {
                    resetHandler.onEventReset();
                } catch (RuntimeException exception) {
                    eventCorePlugin.getLogger().warning("Event reset handler failed for "
                            + resettingMinigame.getDisplayName() + ": " + exception.getMessage());
                }
            }
            EventCore.stopLocationQueue(resettingMinigame.getCommandName());
        }
        activeMinigame = null;
        registeredPlayers.clear();
        EventCore.removeBossBars();
        for (Player player : Bukkit.getOnlinePlayers()) {
            EventCore.removeScoreboard(player);
        }
    }

    /**
     * A registered player who disconnects while the event is preparing or
     * counting down (before it runs) is treated as not registered (pruned).
     */
    public void handlePlayerQuit(final Player player) {
        if (player == null) {
            return;
        }
        if (starting) {
            registeredPlayers.remove(player.getUniqueId());
        }
    }

    /** Cancel timers and remove the registration boss bar when eventcore disables. */
    public void shutdown() {
        if (countdownTask != null) {
            countdownTask.cancel();
            countdownTask = null;
        }
        starting = false;
        if (open) {
            open = false;
            EventCore.removeBossBars();
        }
    }

    private void startCountdown() {
        final EventMinigame minigame = activeMinigame;
        final int generation = startGeneration;
        final JavaPlugin minigamePlugin = resolveMinigamePlugin(minigame);
        final int[] remainingSeconds = {START_COUNTDOWN_SECONDS};
        final boolean[] preparingShown = {false};
        countdownTask = eventCorePlugin.getServer().getScheduler().runTaskTimer(
                eventCorePlugin, () -> {
                    if (generation != startGeneration) {
                        if (countdownTask != null) {
                            countdownTask.cancel();
                            countdownTask = null;
                        }
                        return;
                    }
                    if (remainingSeconds[0] > 0) {
                        if (remainingSeconds[0] == COUNTDOWN_FREEZE_AT_SECONDS) {
                            EventCountdownReadyCheck readyCheck = countdownReadyChecks.get(minigame);
                            if (readyCheck != null && !readyCheck.isReady()) {
                                if (!preparingShown[0]) {
                                    String seconds = String.valueOf(remainingSeconds[0]);
                                    for (Player player : Bukkit.getOnlinePlayers()) {
                                        if (registeredPlayers.contains(player.getUniqueId())) {
                                            EventCore.showTitle(minigamePlugin, player,
                                                    "registration.start.countdown-title",
                                                    "registration.start.preparing-subtitle",
                                                    "seconds", seconds);
                                        }
                                    }
                                    preparingShown[0] = true;
                                }
                                return; // freeze at 3 — preparing subtitle shown once, no countdown sound
                            }
                            preparingShown[0] = false;
                        }
                        String seconds = String.valueOf(remainingSeconds[0]);
                        for (Player player : Bukkit.getOnlinePlayers()) {
                            if (registeredPlayers.contains(player.getUniqueId())) {
                                EventCore.showTitle(minigamePlugin, player,
                                        "registration.start.countdown-title",
                                        "registration.start.countdown-subtitle",
                                        "seconds", seconds);
                                if (remainingSeconds[0] <= 3) {
                                    float pitch;
                                    if (remainingSeconds[0] == 3) {
                                        pitch = 1.1f;
                                    } else if (remainingSeconds[0] == 2) {
                                        pitch = 1.25f;
                                    } else {
                                        pitch = 1.4f;
                                    }
                                    player.playSound(player.getLocation(),
                                            Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, pitch);
                                } else {
                                    player.playSound(player.getLocation(),
                                            Sound.BLOCK_NOTE_BLOCK_HAT, 0.4f, 1.0f);
                                }
                            }
                        }
                        remainingSeconds[0]--;
                        return;
                    }
                    if (countdownTask != null) {
                        countdownTask.cancel();
                        countdownTask = null;
                    }
                    starting = false;
                    EventStartedHandler startedHandler = startedHandlers.get(minigame);
                    if (startedHandler != null) {
                        startedHandler.onEventStarted();
                    }
                    announceStarted(minigamePlugin);
                }, 0L, 20L);
    }

    private void announceStarted(final JavaPlugin minigamePlugin) {
        EventCore.getMessages(minigamePlugin).broadcast("registration.start.started-chat");
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (registeredPlayers.contains(player.getUniqueId())) {
                EventCore.showTitle(minigamePlugin, player,
                        "registration.start.started-title",
                        "registration.start.started-subtitle");
            }
        }
    }

    private void announceOpen() {
        JavaPlugin minigamePlugin = resolveMinigamePlugin(activeMinigame);
        EventCore.getMessages(minigamePlugin).broadcast("registration.open.chat");
        EventCore.showBossBar(minigamePlugin, "registration.open.bossbar",
                resolveBossBarColor(minigamePlugin), -1);
        for (Player player : Bukkit.getOnlinePlayers()) {
            EventCore.showTitle(minigamePlugin, player,
                    "registration.open.title", "registration.open.subtitle");
            EventCore.showScoreboard(minigamePlugin, player,
                    "registration.scoreboard.title", SCOREBOARD_LINE_KEYS);
        }
    }

    private void announceClose() {
        JavaPlugin minigamePlugin = resolveMinigamePlugin(activeMinigame);
        EventCore.getMessages(minigamePlugin).broadcast("registration.close.chat");
        EventCore.removeBossBars();
        for (Player player : Bukkit.getOnlinePlayers()) {
            EventCore.showTitle(minigamePlugin, player,
                    "registration.close.title", "registration.close.subtitle");
            if (!registeredPlayers.contains(player.getUniqueId())) {
                EventCore.removeScoreboard(player);
            }
        }
    }

    /** Minigame plugin that owns the registration texts + boss bar color. */
    private JavaPlugin resolveMinigamePlugin(final EventMinigame minigame) {
        if (minigame != null
                && Bukkit.getPluginManager().getPlugin(minigame.getDisplayName()) instanceof JavaPlugin minigamePlugin) {
            return minigamePlugin;
        }
        eventCorePlugin.getLogger().warning("Minigame plugin not installed: "
                + (minigame == null ? "none" : minigame.getDisplayName()));
        return eventCorePlugin;
    }

    /** Boss bar color from the minigame plugin's config.yml ({@code registration.bossbar-color}). */
    private BossBarColor resolveBossBarColor(final JavaPlugin minigamePlugin) {
        String configured = EventCore.getPluginConfig(minigamePlugin)
                .getString("registration.bossbar-color");
        if (configured != null) {
            try {
                return BossBarColor.valueOf(configured.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                eventCorePlugin.getLogger().warning("Invalid bossbar color '" + configured
                        + "' for " + minigamePlugin.getName() + " in config.yml");
            }
        }
        return BossBarColor.WHITE;
    }
}
