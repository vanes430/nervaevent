package com.github.vanes430.capturetheflag.ui;

import com.github.vanes430.capturetheflag.session.CtfSession;
import com.github.vanes430.capturetheflag.team.CtfTeamService;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.ui.EventTabScoreboardService;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Map;

/**
 * Per-player right-hand TAB scoreboard for Capture The Flag.
 */
public final class CtfScoreboardService {

    private static final List<String> LINE_KEYS = List.of(
            "game.scoreboard.line-1",
            "game.scoreboard.line-2",
            "game.scoreboard.line-3",
            "game.scoreboard.line-4",
            "game.scoreboard.line-5",
            "game.scoreboard.line-6");

    private final CtfSession session;
    private final EventTabScoreboardService tabScoreboard;
    private BukkitTask refreshTask;

    public CtfScoreboardService(final CtfSession session) {
        this.session = session;
        this.tabScoreboard = new EventTabScoreboardService(
                session.plugin(),
                "capturetheflag",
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
            EventCore.removeScoreboard(player);
            String title = toLegacy(resolve(player, session.plugin().getMessages().getRawMessage("game.scoreboard.title"), placeholders));
            List<String> lines = buildLegacyLines(player, placeholders);
            tabScoreboard.show(player, title, lines);
        } else {
            EventCore.showScoreboard(session.plugin(), player, "game.scoreboard.title",
                    LINE_KEYS, placeholders);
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
        CtfTeamService.CtfTeam team = session.teamService().getTeam(player.getUniqueId());
        int lives = session.combatService().getLivesRemaining(player.getUniqueId());
        int maxLives = session.settings().getRespawnLives();
        int currentSession = session.flagService().getCurrentSession();
        int maxSessions = session.settings().getFlagSessions();
        String flagStatus = session.flagService().getStatusText();
        int teamsAlive = session.teamService().activeTeamCount();
        return Map.of(
                "team", team != null ? team.name : "-",
                "color", team != null ? team.colorTag : "<gray>",
                "lives", String.valueOf(lives),
                "max_lives", String.valueOf(maxLives),
                "session", String.valueOf(currentSession),
                "max_sessions", String.valueOf(maxSessions),
                "flag_status", flagStatus,
                "teams_alive", String.valueOf(teamsAlive));
    }

    private static String resolve(final Player player, final String template, final Map<String, String> placeholders) {
        String out = template;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            out = out.replace("<" + entry.getKey() + ">", entry.getValue());
        }
        return EventCore.resolvePlaceholders(player, out);
    }
}
