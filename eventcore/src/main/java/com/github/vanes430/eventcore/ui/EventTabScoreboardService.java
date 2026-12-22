package com.github.vanes430.eventcore.ui;

import me.neznamy.tab.api.TabAPI;
import me.neznamy.tab.api.TabPlayer;
import me.neznamy.tab.api.scoreboard.Scoreboard;
import me.neznamy.tab.api.scoreboard.ScoreboardManager;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.eventcore.EventCore;

/**
 * Shared optional TAB-API scoreboard sidebar service. One TAB scoreboard is
 * created per player so different per-player lines (e.g. kill counts) can be
 * rendered without custom placeholders.
 * <p>
 * An instance holds per-player state and therefore belongs to one minigame
 * session. Availability is delegated to the caller via {@link Availability}
 * so EventCore stays decoupled from minigame-specific settings types. When
 * unavailable, callers fall back to EventCore's Bukkit scoreboard API.
 */
public final class EventTabScoreboardService {

    /** Callback supplied by the caller to gate whether TAB scoreboards may be used. */
    public interface Availability {
        /** @return {@code true} when TAB scoreboards are enabled and permitted */
        boolean isAvailable();
    }

    private final JavaPlugin plugin;
    private final String namespace;
    private final Availability availability;
    private final Map<UUID, Scoreboard> scoreboards = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastContents = new ConcurrentHashMap<>();
    private final Set<UUID> shownPlayers = ConcurrentHashMap.newKeySet();

    /**
     * Create a new per-session TAB scoreboard service.
     *
     * @param plugin       owner plugin
     * @param namespace    prefix used for TAB scoreboard names (e.g. {@code "risinglava"})
     * @param availability caller-supplied availability gate
     */
    public EventTabScoreboardService(final JavaPlugin plugin, final String namespace,
                                     final Availability availability) {
        this.plugin = plugin;
        this.namespace = namespace;
        this.availability = availability;
    }

    /**
     * @return {@code true} when TAB scoreboards are enabled and the TAB API is usable
     */
    public boolean isAvailable() {
        return activeHandles() != null;
    }

    /**
     * @param uuid player UUID
     * @return {@code true} when a TAB scoreboard is currently stored for this player
     */
    public boolean hasScoreboard(final UUID uuid) {
        return uuid != null && scoreboards.containsKey(uuid);
    }

    /**
     * Show (or recreate) a TAB scoreboard for one player.
     *
     * @param player player to show the scoreboard to
     * @param title  scoreboard title
     * @param lines  scoreboard lines
     */
    public void show(final Player player, final String title, final List<String> lines) {
        if (player == null) {
            return;
        }
        ActiveHandles handles = activeHandles();
        if (handles == null) {
            return;
        }
        TabPlayer tabPlayer = EventTabSupport.loadedTabPlayer(handles.api(), player);
        if (tabPlayer == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        try {
            Scoreboard scoreboard = scoreboards.get(uuid);
            if (scoreboard == null || !isRegistered(handles.manager(), scoreboard)) {
                if (scoreboard != null) {
                    unregister(handles.manager(), scoreboard);
                }
                scoreboard = create(handles.manager(), uuid, title, lines);
                scoreboards.put(uuid, scoreboard);
                lastContents.put(uuid, contentKey(title, lines));
            } else {
                updateContent(scoreboard, uuid, title, lines);
            }
            handles.manager().showScoreboard(tabPlayer, scoreboard);
            shownPlayers.add(uuid);
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
    }

    /**
     * Update a player's TAB scoreboard content without re-showing it when
     * already visible (falls back to {@link #show} when not shown).
     *
     * @param player player whose scoreboard should be updated
     * @param title  scoreboard title
     * @param lines  scoreboard lines
     */
    public void update(final Player player, final String title, final List<String> lines) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        Scoreboard scoreboard = scoreboards.get(uuid);
        if (scoreboard == null || !shownPlayers.contains(uuid)) {
            show(player, title, lines);
            return;
        }
        ActiveHandles handles = activeHandles();
        if (handles == null) {
            return;
        }
        if (!isRegistered(handles.manager(), scoreboard)) {
            show(player, title, lines);
            return;
        }
        try {
            updateContent(scoreboard, uuid, title, lines);
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
    }

    /**
     * Remove the TAB scoreboard for a single player.
     *
     * @param player player to remove
     */
    public void remove(final Player player) {
        if (player == null) {
            return;
        }
        removeByUuid(player.getUniqueId());
    }

    /** Remove all TAB scoreboards managed by this service (e.g. on session end). */
    public void clear() {
        for (UUID uuid : new ArrayList<>(scoreboards.keySet())) {
            removeByUuid(uuid);
        }
        shownPlayers.clear();
        lastContents.clear();
    }

    private ActiveHandles activeHandles() {
        if (plugin == null || availability == null || !availability.isAvailable()) {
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
        try {
            ScoreboardManager manager = api.getScoreboardManager();
            if (manager == null) {
                return null;
            }
            return new ActiveHandles(api, manager);
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
    }

    private Scoreboard create(final ScoreboardManager manager, final UUID uuid,
                              final String title, final List<String> lines) {
        String name = namespace + "_" + uuid.toString().replace("-", "");
        Scoreboard existing = manager.getRegisteredScoreboards().get(name);
        if (existing != null) {
            unregister(manager, existing);
        }
        return manager.createScoreboard(name, title, lines);
    }

    private void updateContent(final Scoreboard scoreboard, final UUID uuid,
                               final String title, final List<String> lines) {
        String key = contentKey(title, lines);
        if (key.equals(lastContents.get(uuid))) {
            return;
        }
        scoreboard.setTitle(title);
        scoreboard.setLines(lines);
        lastContents.put(uuid, key);
    }

    private void removeByUuid(final UUID uuid) {
        shownPlayers.remove(uuid);
        lastContents.remove(uuid);
        Scoreboard scoreboard = scoreboards.remove(uuid);
        if (scoreboard == null) {
            return;
        }
        ScoreboardManager manager = null;
        try {
            TabAPI api = TabAPI.getInstance();
            if (api != null) {
                manager = api.getScoreboardManager();
            }
        } catch (RuntimeException | LinkageError exception) {
            manager = null;
        }
        if (manager == null) {
            try {
                scoreboard.unregister();
            } catch (RuntimeException | LinkageError exception) {
                // TAB API is temporarily unavailable — ignore.
            }
            return;
        }
        unregister(manager, scoreboard);
    }

    /**
     * Remove a scoreboard from TAB's manager and clear its line features so
     * TAB does not retain stale scoreboard lines.
     */
    private static void unregister(final ScoreboardManager manager, final Scoreboard scoreboard) {
        if (scoreboard == null) {
            return;
        }
        try {
            if (manager.getRegisteredScoreboards().get(scoreboard.getName()) == scoreboard) {
                manager.removeScoreboard(scoreboard);
            } else {
                scoreboard.unregister();
            }
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
        try {
            while (!scoreboard.getLines().isEmpty()) {
                scoreboard.removeLine(scoreboard.getLines().size() - 1);
            }
        } catch (RuntimeException | LinkageError exception) {
            // TAB API is temporarily unavailable — ignore.
        }
    }

    private static boolean isRegistered(final ScoreboardManager manager, final Scoreboard scoreboard) {
        try {
            return manager.getRegisteredScoreboards().get(scoreboard.getName()) == scoreboard;
        } catch (RuntimeException | LinkageError exception) {
            return false;
        }
    }

    private static String contentKey(final String title, final List<String> lines) {
        return title + '\u0000' + String.join("\u0000", lines);
    }

    private record ActiveHandles(TabAPI api, ScoreboardManager manager) {
    }
}
