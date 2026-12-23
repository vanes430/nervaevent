package com.github.vanes430.pacman.ui;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.ui.EventTabScoreboardService;
import com.github.vanes430.pacman.combat.EatCombatService;
import com.github.vanes430.pacman.session.PacmanSession;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Map;

/**
 * Per-player right-hand scoreboard (EventTabScoreboardService + Bukkit fallback)
 * displaying Size, Score, Lives, Alive count, Rank, and time.
 */
public final class PacmanScoreboardService {

    private static final List<String> SCOREBOARD_LINE_KEYS = List.of(
            "game.scoreboard.line-1",
            "game.scoreboard.line-2",
            "game.scoreboard.line-3",
            "game.scoreboard.line-4",
            "game.scoreboard.line-5",
            "game.scoreboard.line-6");

    private final PacmanSession session;
    private final EventTabScoreboardService tabScoreboard;
    private BukkitTask refreshTask;

    public PacmanScoreboardService(final PacmanSession session) {
        this.session = session;
        this.tabScoreboard = new EventTabScoreboardService(
                session.plugin(),
                "pacman",
                () -> session.settings().isTabEnabled()
                        && session.settings().isTabScoreboardEnabled());
    }

    public void start() {
        for (Player player : session.onlineParticipants()) {
            showPlayer(player);
        }
        refreshTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), this::updateAll, 20L, 20L);
    }

    public void stop() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
        tabScoreboard.clear();
        for (Player player : session.onlineParticipants()) {
            EventCore.removeScoreboard(player);
        }
    }

    public void showPlayer(final Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Map<String, String> placeholders = placeholdersFor(player);
        if (tabScoreboard.isAvailable()) {
            // Always remove EventCore's registration scoreboard before showing the TAB game scoreboard.
            EventCore.removeScoreboard(player);
            String title = toLegacy(resolve(player, session.plugin().getMessages().getRawMessage("game.scoreboard.title"), placeholders));
            List<String> lines = buildLegacyLines(player, placeholders);
            tabScoreboard.show(player, title, lines);
        } else {
            EventCore.showScoreboard(session.plugin(), player, "game.scoreboard.title",
                    SCOREBOARD_LINE_KEYS, placeholders);
        }
    }

    public void updatePlayer(final Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Map<String, String> placeholders = placeholdersFor(player);
        if (tabScoreboard.isAvailable()) {
            String title = toLegacy(resolve(player, session.plugin().getMessages().getRawMessage("game.scoreboard.title"), placeholders));
            List<String> lines = buildLegacyLines(player, placeholders);
            if (!tabScoreboard.hasScoreboard(player.getUniqueId())) {
                EventCore.removeScoreboard(player);
                tabScoreboard.show(player, title, lines);
            } else {
                tabScoreboard.update(player, title, lines);
            }
        } else {
            EventCore.updateScoreboardPlaceholders(player, placeholders);
        }
    }

    public void updateAll() {
        if (!session.isRunning()) {
            return;
        }
        for (Player player : session.onlineParticipants()) {
            updatePlayer(player);
        }
    }

    public void removePlayer(final Player player) {
        if (player == null) {
            return;
        }
        tabScoreboard.remove(player);
        EventCore.removeScoreboard(player);
    }

    private List<String> buildLegacyLines(final Player player, final Map<String, String> placeholders) {
        var messages = session.plugin().getMessages();
        return List.of(
                toLegacy(resolve(player, messages.getRawMessage("game.scoreboard.line-1"), placeholders)),
                toLegacy(resolve(player, messages.getRawMessage("game.scoreboard.line-2"), placeholders)),
                toLegacy(resolve(player, messages.getRawMessage("game.scoreboard.line-3"), placeholders)),
                toLegacy(resolve(player, messages.getRawMessage("game.scoreboard.line-4"), placeholders)),
                toLegacy(resolve(player, messages.getRawMessage("game.scoreboard.line-5"), placeholders)),
                toLegacy(resolve(player, messages.getRawMessage("game.scoreboard.line-6"), placeholders)));
    }

    private static String toLegacy(final String miniMessage) {
        return LegacyComponentSerializer.legacySection()
                .serialize(EventCore.parseMiniMessage(miniMessage));
    }

    private Map<String, String> placeholdersFor(final Player player) {
        PacmanSession.Participant data = session.getParticipant(player.getUniqueId());
        double mass = session.sizeService().getMass(player.getUniqueId());
        double size = session.sizeService().massToScale(mass);
        long points = Math.round(mass);
        int lives = data != null ? data.respawnsRemaining : 0;
        int maxLives = session.settings().getRespawnLives();
        int alive = session.aliveCount();
        int rank = session.rankOf(player.getUniqueId());
        return Map.of(
                "size", EatCombatService.formatSize(size),
                "points", String.valueOf(points),
                "lives", String.valueOf(lives),
                "max_lives", String.valueOf(maxLives),
                "alive", String.valueOf(alive),
                "rank", String.valueOf(rank));
    }

    private static String resolve(final Player player, final String template, final Map<String, String> placeholders) {
        String out = template;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            out = out.replace("<" + entry.getKey() + ">", entry.getValue());
        }
        return EventCore.resolvePlaceholders(player, out);
    }
}
