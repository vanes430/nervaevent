package com.github.vanes430.eventcore.ui;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.placeholder.InternalPlaceholderService;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.config.MessageManager;
import com.github.vanes430.eventcore.util.MiniMessageService;
import com.github.vanes430.eventcore.placeholder.PlaceholderService;

/** Sidebar scoreboard helper (the panel on the right side of the screen), per player. */
public final class ScoreboardManager {

    private static final String OBJECTIVE_NAME = "eventcore";
    private static final long REFRESH_PERIOD_TICKS = 20L;

    private final EventCorePlugin eventCorePlugin;
    private final MessageManager messageManager;
    private final MiniMessageService miniMessageService;
    private final PlaceholderService placeholderService;
    private final InternalPlaceholderService internalPlaceholderService;
    private final Map<UUID, ActiveScoreboard> activeScoreboards = new ConcurrentHashMap<>();

    public ScoreboardManager(final EventCorePlugin eventCorePlugin,
                             final MessageManager messageManager,
                             final MiniMessageService miniMessageService,
                             final PlaceholderService placeholderService,
                             final InternalPlaceholderService internalPlaceholderService) {
        this.eventCorePlugin = eventCorePlugin;
        this.messageManager = messageManager;
        this.miniMessageService = miniMessageService;
        this.placeholderService = placeholderService;
        this.internalPlaceholderService = internalPlaceholderService;
    }

    /**
     * Show a sidebar scoreboard to one player.
     * <p>
     * The title and every line are read from {@code plugin}'s
     * {@code messages.yml} by key. EventCore's standalone placeholders
     * ({@code %eventcore_time_wib%}, {@code %eventcore_player_name%}) are
     * resolved for the player, then PlaceholderAPI placeholders, then the
     * text is parsed as MiniMessage. Line index 0 is the top line. Red score
     * numbers are hidden.
     * <p>
     * The scoreboard re-renders every second (Bukkit scheduler), so the time
     * placeholder keeps ticking. Calling this again replaces the old bar.
     */
    public void showScoreboard(final JavaPlugin plugin, final Player player,
                               final String titleKey, final List<String> lineKeys) {
        showScoreboard(plugin, player, titleKey, lineKeys, Map.of());
    }

    /**
     * Same as {@link #showScoreboard(JavaPlugin, Player, String, List)} with
     * extra MiniMessage placeholders: {@code <key>} → value.
     */
    public void showScoreboard(final JavaPlugin plugin, final Player player,
                               final String titleKey, final List<String> lineKeys,
                               final Map<String, String> placeholders) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin must not be null");
        }
        if (player == null) {
            throw new IllegalArgumentException("player must not be null");
        }
        if (titleKey == null || titleKey.isBlank()) {
            throw new IllegalArgumentException("titleKey must not be blank");
        }
        if (lineKeys == null) {
            throw new IllegalArgumentException("lineKeys must not be null");
        }
        for (String lineKey : lineKeys) {
            if (lineKey == null || lineKey.isBlank()) {
                throw new IllegalArgumentException("lineKeys must not contain blank keys");
            }
        }

        // Replace any previous scoreboard for this player.
        ActiveScoreboard previous = activeScoreboards.remove(player.getUniqueId());
        if (previous != null) {
            previous.cancel();
        }

        MessageFile messages = messageManager.getMessages(plugin);
        Map<String, String> placeholderCopy = new ConcurrentHashMap<>();
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    placeholderCopy.put(entry.getKey(), entry.getValue());
                }
            }
        }

        Scoreboard scoreboard = Bukkit.getScoreboardManager().getNewScoreboard();
        Component title = resolveComponent(messages.getRawMessage(titleKey), player, placeholderCopy);
        Objective objective = scoreboard.registerNewObjective(
                OBJECTIVE_NAME, Criteria.DUMMY, title, RenderType.INTEGER);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);

        int lineCount = lineKeys.size();
        for (int index = 0; index < lineCount; index++) {
            Component line = resolveComponent(messages.getRawMessage(lineKeys.get(index)), player,
                    placeholderCopy);
            Score score = objective.getScore(entryName(index));
            score.customName(line);
            score.numberFormat(NumberFormat.blank());
            score.setScore(lineCount - index);
        }

        player.setScoreboard(scoreboard);

        ActiveScoreboard activeScoreboard = new ActiveScoreboard(
                player, objective, messages, titleKey, List.copyOf(lineKeys), placeholderCopy);
        BukkitTask refreshTask = eventCorePlugin.getServer().getScheduler().runTaskTimer(
                eventCorePlugin, () -> refreshScoreboard(activeScoreboard),
                REFRESH_PERIOD_TICKS, REFRESH_PERIOD_TICKS);
        activeScoreboard.setRefreshTask(refreshTask);
        activeScoreboards.put(player.getUniqueId(), activeScoreboard);
    }

    /**
     * Replace the extra placeholders of a player's active scoreboard and
     * re-render it immediately (no-op when the player has no active
     * scoreboard).
     */
    public void updateScoreboardPlaceholders(final Player player,
                                             final Map<String, String> placeholders) {
        if (player == null) {
            throw new IllegalArgumentException("player must not be null");
        }
        ActiveScoreboard activeScoreboard = activeScoreboards.get(player.getUniqueId());
        if (activeScoreboard == null) {
            return;
        }
        replacePlaceholders(activeScoreboard, placeholders);
        if (player.isOnline()) {
            refreshScoreboard(activeScoreboard);
        }
    }

    /**
     * Replace the extra placeholders of a player's active scoreboard without
     * re-rendering it. The values are picked up by the next scheduled refresh
     * (once per second), so a caller timer never doubles the render frequency.
     * No-op when the player has no active scoreboard.
     */
    public void setScoreboardPlaceholders(final Player player,
                                          final Map<String, String> placeholders) {
        if (player == null) {
            throw new IllegalArgumentException("player must not be null");
        }
        ActiveScoreboard activeScoreboard = activeScoreboards.get(player.getUniqueId());
        if (activeScoreboard == null) {
            return;
        }
        replacePlaceholders(activeScoreboard, placeholders);
    }

    /** Remove the sidebar scoreboard from one player (restores the main scoreboard). */
    public void removeScoreboard(final Player player) {
        if (player == null) {
            throw new IllegalArgumentException("player must not be null");
        }
        ActiveScoreboard active = activeScoreboards.remove(player.getUniqueId());
        if (active != null) {
            active.cancel();
        }
        player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    /** Cancel all refresh tasks (called when eventcore disables). */
    public void shutdown() {
        for (ActiveScoreboard active : activeScoreboards.values()) {
            active.cancel();
        }
        activeScoreboards.clear();
    }

    private void refreshScoreboard(final ActiveScoreboard activeScoreboard) {
        Player player = activeScoreboard.player;
        if (!player.isOnline()) {
            activeScoreboards.remove(player.getUniqueId(), activeScoreboard);
            activeScoreboard.cancel();
            return;
        }
        MessageFile messages = activeScoreboard.messages;
        Map<String, String> placeholders = activeScoreboard.placeholders;
        activeScoreboard.objective.displayName(
                resolveComponent(messages.getRawMessage(activeScoreboard.titleKey), player, placeholders));
        for (int index = 0; index < activeScoreboard.lineKeys.size(); index++) {
            Component line = resolveComponent(
                    messages.getRawMessage(activeScoreboard.lineKeys.get(index)), player, placeholders);
            activeScoreboard.objective.getScore(entryName(index)).customName(line);
        }
    }

    private Component resolveComponent(final String rawMiniMessage, final Player player,
                                       final Map<String, String> placeholders) {
        String withInternalPlaceholders = internalPlaceholderService.resolve(player, rawMiniMessage);
        String withPlaceholders = placeholderService.setPlaceholders(player, withInternalPlaceholders);
        if (placeholders == null || placeholders.isEmpty()) {
            return miniMessageService.parse(withPlaceholders);
        }
        TagResolver[] resolvers = new TagResolver[placeholders.size()];
        int index = 0;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            resolvers[index++] = Placeholder.unparsed(entry.getKey(), entry.getValue());
        }
        return miniMessageService.parse(withPlaceholders, resolvers);
    }

    private static void replacePlaceholders(final ActiveScoreboard activeScoreboard,
                                            final Map<String, String> placeholders) {
        activeScoreboard.placeholders.clear();
        if (placeholders == null) {
            return;
        }
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                activeScoreboard.placeholders.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private static String entryName(final int index) {
        return "eventcore_line_" + index;
    }

    private static final class ActiveScoreboard {
        private final Player player;
        private final Objective objective;
        private final MessageFile messages;
        private final String titleKey;
        private final List<String> lineKeys;
        private final Map<String, String> placeholders;
        private BukkitTask refreshTask;

        private ActiveScoreboard(final Player player, final Objective objective,
                                 final MessageFile messages, final String titleKey,
                                 final List<String> lineKeys, final Map<String, String> placeholders) {
            this.player = player;
            this.objective = objective;
            this.messages = messages;
            this.titleKey = titleKey;
            this.lineKeys = lineKeys;
            this.placeholders = placeholders;
        }

        private void setRefreshTask(final BukkitTask refreshTask) {
            this.refreshTask = refreshTask;
        }

        private void cancel() {
            if (refreshTask != null) {
                refreshTask.cancel();
                refreshTask = null;
            }
        }
    }
}
