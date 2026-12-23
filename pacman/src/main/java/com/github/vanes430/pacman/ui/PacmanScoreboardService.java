package com.github.vanes430.pacman.ui;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.ui.EventTabScoreboardService;
import com.github.vanes430.pacman.combat.EatCombatService;
import com.github.vanes430.pacman.session.PacmanSession;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player right-hand scoreboard (EventTabScoreboardService + Bukkit fallback)
 * AND live per-player BossBar displaying Size, Points/Eats, and Lives/Respawns.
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
    private final Map<UUID, BossBar> bossBars = new ConcurrentHashMap<>();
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
        for (BossBar bar : bossBars.values()) {
            bar.removeAll();
        }
        bossBars.clear();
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
        String title = toLegacy(resolve(player, session.plugin().getMessages().getRawMessage("game.scoreboard.title"), placeholders));
        List<String> lines = buildLegacyLines(player, placeholders);
        if (tabScoreboard.isAvailable()) {
            tabScoreboard.show(player, title, lines);
        } else {
            EventCore.showScoreboard(session.plugin(), player, "game.scoreboard.title",
                    SCOREBOARD_LINE_KEYS, placeholders);
        }
        ensureBossBar(player, placeholders);
    }

    public void updatePlayer(final Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Map<String, String> placeholders = placeholdersFor(player);
        if (tabScoreboard.isAvailable()) {
            String title = toLegacy(resolve(player, session.plugin().getMessages().getRawMessage("game.scoreboard.title"), placeholders));
            List<String> lines = buildLegacyLines(player, placeholders);
            tabScoreboard.update(player, title, lines);
        } else {
            if (!EventCore.hasScoreboard(player)) {
                EventCore.showScoreboard(session.plugin(), player, "game.scoreboard.title",
                        SCOREBOARD_LINE_KEYS, placeholders);
            } else {
                EventCore.setScoreboardPlaceholders(player, placeholders);
            }
        }
        ensureBossBar(player, placeholders);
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
        BossBar bar = bossBars.remove(player.getUniqueId());
        if (bar != null) {
            bar.removeAll();
        }
        tabScoreboard.remove(player);
        EventCore.removeScoreboard(player);
    }

    private void ensureBossBar(final Player player, final Map<String, String> placeholders) {
        String text = resolve(player, session.plugin().getMessages().getRawMessage("game.bossbar.stats"), placeholders);
        double size = session.sizeService().getSize(player.getUniqueId());
        double min = session.settings().getMinSize();
        double max = session.settings().getMaxSize();
        double progress = max > min ? Math.max(0.0, Math.min(1.0, (size - min) / (max - min))) : 1.0;

        BossBar bar = bossBars.computeIfAbsent(player.getUniqueId(), uuid -> {
            BossBar created = Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SOLID);
            created.addPlayer(player);
            return created;
        });
        String legacy = LegacyComponentSerializer.legacySection()
                .serialize(EventCore.parseMiniMessage(text));
        bar.setTitle(legacy);
        bar.setProgress(progress);
        if (!bar.getPlayers().contains(player)) {
            bar.addPlayer(player);
        }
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
