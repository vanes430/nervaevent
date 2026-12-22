package com.github.vanes430.eventcore.ui;

import me.neznamy.tab.api.TabAPI;
import me.neznamy.tab.api.TabPlayer;
import me.neznamy.tab.api.bossbar.BarColor;
import me.neznamy.tab.api.bossbar.BarStyle;
import me.neznamy.tab.api.bossbar.BossBar;
import me.neznamy.tab.api.bossbar.BossBarManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.github.vanes430.eventcore.EventCore;

/**
 * Shared TAB-API boss bar wrapper used by minigame plugins when TAB is
 * installed. Handles are cached per {@code pluginName + "/" + role} so TAB
 * does not create a new boss bar object on every phase/border step.
 * <p>
 * All TAB API calls are guarded with {@code try/catch (RuntimeException | LinkageError)}
 * because TAB can be absent, disabled, or reloaded mid-session. Static factory
 * methods return {@code null} when the TAB boss bar cannot be acquired, so
 * callers can fall back to EventCore's Bukkit boss bar API.
 */
public final class EventTabBossBar {

    private static final Map<String, EventTabBossBar> SHARED_BARS = new HashMap<>();

    private final JavaPlugin plugin;
    private final TabAPI api;
    private final BossBarManager manager;
    private final BossBar bossBar;
    private String messageKey;
    private int totalSeconds;
    private BukkitTask countdownTask;
    private boolean removed;

    private EventTabBossBar(final JavaPlugin plugin, final TabAPI api,
                            final BossBarManager manager, final BossBar bossBar) {
        this.plugin = plugin;
        this.api = api;
        this.manager = manager;
        this.bossBar = bossBar;
    }

    /**
     * Show a static TAB boss bar (full progress, no countdown).
     *
     * @param plugin     owner plugin
     * @param role       logical role within the plugin (e.g. {@code "border"})
     * @param messageKey key in the plugin's {@code messages.yml}
     * @param color      boss bar color
     * @param players    initial audience
     * @return the handle, or {@code null} when TAB boss bars are unavailable
     */
    public static EventTabBossBar showStatic(final JavaPlugin plugin, final String role,
                                             final String messageKey, final BossBarColor color,
                                             final Collection<? extends Player> players) {
        EventTabBossBar handle = acquire(plugin, role);
        if (handle == null) {
            return null;
        }
        try {
            handle.cancelCountdown();
            handle.bossBar.setTitle(renderTitle(handle.plugin, messageKey, -1L));
            handle.bossBar.setProgress(100.0f);
            handle.bossBar.setColor(toTabColor(color));
            handle.bossBar.setStyle(BarStyle.PROGRESS);
            handle.syncPlayers(players);
            return handle;
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
    }

    /**
     * Show a TAB boss bar with a countdown progress bar; the bar stays at
     * {@code 0:00} until {@link #hide()} or the next show call.
     *
     * @param plugin       owner plugin
     * @param role         logical role within the plugin
     * @param messageKey   key in the plugin's {@code messages.yml}
     * @param color        boss bar color
     * @param players      initial audience
     * @param totalSeconds countdown duration in seconds
     * @return the handle, or {@code null} when TAB boss bars are unavailable
     */
    public static EventTabBossBar showCountdown(final JavaPlugin plugin, final String role,
                                                final String messageKey, final BossBarColor color,
                                                final Collection<? extends Player> players,
                                                final int totalSeconds) {
        if (totalSeconds < 1) {
            return null;
        }
        EventTabBossBar handle = acquire(plugin, role);
        if (handle == null) {
            return null;
        }
        try {
            handle.cancelCountdown();
            handle.messageKey = messageKey;
            handle.totalSeconds = totalSeconds;
            handle.bossBar.setTitle(renderTitle(handle.plugin, messageKey, totalSeconds));
            handle.bossBar.setProgress(100.0f);
            handle.bossBar.setColor(toTabColor(color));
            handle.bossBar.setStyle(BarStyle.PROGRESS);
            handle.syncPlayers(players);
            handle.startCountdown();
            return handle;
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
    }

    /**
     * Add a single player to this boss bar when TAB has loaded them.
     *
     * @param player player to add
     */
    public void addPlayer(final Player player) {
        if (removed || player == null) {
            return;
        }
        try {
            TabPlayer tabPlayer = EventTabSupport.loadedTabPlayer(api, player);
            if (tabPlayer != null) {
                bossBar.addPlayer(tabPlayer);
            }
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
    }

    /**
     * Remove a single player from this boss bar.
     *
     * @param player player to remove
     */
    public void removePlayer(final Player player) {
        if (player == null) {
            return;
        }
        try {
            TabPlayer tabPlayer = api.getPlayer(player.getUniqueId());
            if (tabPlayer != null) {
                bossBar.removePlayer(tabPlayer);
            }
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
    }

    /**
     * Replace the current audience with the supplied players.
     *
     * @param players desired audience, may be {@code null} (treats as empty)
     */
    public void syncPlayers(final Collection<? extends Player> players) {
        Set<UUID> desired = new HashSet<>();
        if (players != null) {
            for (Player player : players) {
                if (player != null) {
                    desired.add(player.getUniqueId());
                }
            }
        }
        try {
            for (TabPlayer tabPlayer : new ArrayList<>(bossBar.getPlayers())) {
                if (!desired.contains(tabPlayer.getUniqueId())) {
                    bossBar.removePlayer(tabPlayer);
                }
            }
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
        if (players != null) {
            for (Player player : players) {
                if (player != null) {
                    addPlayer(player);
                }
            }
        }
    }

    /** Hide this bar from all players without removing it from TAB's cache. */
    public void hide() {
        cancelCountdown();
        clearPlayers();
    }

    /** Permanently remove this boss bar from TAB's manager (idempotent). */
    public void remove() {
        if (removed) {
            return;
        }
        removed = true;
        cancelCountdown();
        clearPlayers();
        try {
            manager.removeBossBar(bossBar);
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
    }

    /** Remove all cached shared boss bar handles (called on plugin disable). */
    public static void clearShared() {
        for (EventTabBossBar handle : new ArrayList<>(SHARED_BARS.values())) {
            handle.remove();
        }
        SHARED_BARS.clear();
    }

    private static EventTabBossBar acquire(final JavaPlugin plugin, final String role) {
        if (plugin == null || role == null || role.isBlank()) {
            return null;
        }
        if (!EventCore.isTabPluginPresent()) {
            return null;
        }
        TabAPI api;
        try {
            api = TabAPI.getInstance();
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
        if (api == null) {
            return null;
        }
        BossBarManager manager;
        try {
            manager = api.getBossBarManager();
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
        if (manager == null) {
            return null;
        }

        String key = plugin.getName() + "/" + role;
        EventTabBossBar existing = SHARED_BARS.get(key);
        if (existing != null && existing.manager == manager && !existing.removed
                && isRegistered(manager, existing.bossBar)) {
            return existing;
        }
        if (existing != null) {
            existing.remove();
            SHARED_BARS.remove(key);
        }
        try {
            // Placeholder title to avoid an empty title frame before the next setTitle.
            BossBar bossBar = manager.createBossBar(
                    " ", 100.0f, BarColor.PURPLE, BarStyle.PROGRESS);
            EventTabBossBar handle = new EventTabBossBar(plugin, api, manager, bossBar);
            SHARED_BARS.put(key, handle);
            return handle;
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
    }

    private static boolean isRegistered(final BossBarManager manager, final BossBar bossBar) {
        try {
            return manager.getRegisteredBossBars().get(bossBar.getName()) == bossBar;
        } catch (RuntimeException | LinkageError exception) {
            return false;
        }
    }

    private void clearPlayers() {
        try {
            for (TabPlayer tabPlayer : new ArrayList<>(bossBar.getPlayers())) {
                bossBar.removePlayer(tabPlayer);
            }
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
    }

    private void startCountdown() {
        if (totalSeconds < 1) {
            return;
        }
        final long totalTicks = totalSeconds * 20L;
        final long[] elapsedTicks = {0L};
        final long[] lastRenderedSeconds = {totalSeconds};
        countdownTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (removed) {
                cancelCountdown();
                return;
            }
            elapsedTicks[0]++;
            long remainingTicks = totalTicks - elapsedTicks[0];
            try {
                if (remainingTicks <= 0L) {
                    bossBar.setProgress(0.0f);
                    if (lastRenderedSeconds[0] != 0L) {
                        bossBar.setTitle(renderTitle(plugin, messageKey, 0L));
                        lastRenderedSeconds[0] = 0L;
                    }
                    cancelCountdown();
                    return;
                }
                bossBar.setProgress(100.0f * (float) remainingTicks / (float) totalTicks);
                long remainingSeconds = (remainingTicks + 19L) / 20L;
                if (remainingSeconds != lastRenderedSeconds[0]) {
                    bossBar.setTitle(renderTitle(plugin, messageKey, remainingSeconds));
                    lastRenderedSeconds[0] = remainingSeconds;
                }
            } catch (RuntimeException | LinkageError exception) {
                cancelCountdown();
            }
        }, 1L, 1L);
    }

    private void cancelCountdown() {
        if (countdownTask != null) {
            countdownTask.cancel();
            countdownTask = null;
        }
    }

    private static String renderTitle(final JavaPlugin plugin, final String messageKey,
                                      final long remainingSeconds) {
        String raw = EventCore.getMessages(plugin).getRawMessage(messageKey);
        String resolved = EventCore.resolvePlaceholders(null, raw);
        if (remainingSeconds >= 0L) {
            resolved = resolved.replace("<time>", formatTime(remainingSeconds));
        }
        return resolved;
    }

    private static String formatTime(final long totalSeconds) {
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    private static BarColor toTabColor(final BossBarColor color) {
        if (color == null) {
            return BarColor.PURPLE;
        }
        try {
            return BarColor.valueOf(color.name());
        } catch (IllegalArgumentException exception) {
            return BarColor.PURPLE;
        }
    }
}
