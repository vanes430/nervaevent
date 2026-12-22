package com.github.vanes430.risinglava.ui;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.ui.EventTabScoreboardService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.phase.RisingLavaPhaseController;
import com.github.vanes430.risinglava.combat.RisingLavaParticipantRegistry;
import com.github.vanes430.risinglava.session.RisingLavaSession;

/**
 * Papan skor RisingLava: placeholder peserta, kill per pemain, dan perkiraan
 * waktu menuju langkah lava/border berikutnya. Memakai TAB-API bila fitur
 * scoreboard TAB aktif, atau fallback ke scoreboard Bukkit (EventCore).
 */
public final class RisingLavaScoreboardService {

    private static final String SCOREBOARD_TITLE_KEY = "game.scoreboard.title";
    private static final List<String> SCOREBOARD_LINE_KEYS = List.of(
            "game.scoreboard.line-1",
            "game.scoreboard.line-2",
            "game.scoreboard.line-3",
            "game.scoreboard.line-4",
            "game.scoreboard.line-5",
            "game.scoreboard.line-6",
            "game.scoreboard.line-7");

    private final RisingLavaSession session;
    private final EventTabScoreboardService tabScoreboardService;
    private final Map<UUID, Integer> killCounts = new ConcurrentHashMap<>();
    private final Set<UUID> bukkitScoreboardPlayers = ConcurrentHashMap.newKeySet();
    private BukkitTask scoreboardTask;

    public RisingLavaScoreboardService(final RisingLavaSession session) {
        this.session = session;
        this.tabScoreboardService = new EventTabScoreboardService(
                session.plugin(),
                "risinglava",
                () -> session.settings().getTab().enabled()
                        && session.settings().getTab().scoreboardEnabled());
    }

    /** Reset penghitung kill pada awal sesi. */
    public void reset() {
        killCounts.clear();
    }

    /** Mulai satu tugas tiap detik untuk mendorong placeholder scoreboard. */
    public void start() {
        if (session.settings().getEffects().liveScoreboard()) {
            scoreboardTask = Bukkit.getScheduler().runTaskTimer(
                    session.plugin(), this::tick, 20L, 20L);
        }
    }

    private void tick() {
        if (!session.isRunning()) {
            return;
        }
        if (session.settings().getEffects().liveScoreboard()) {
            pushGameScoreboardPlaceholders();
        }
    }

    public void stop() {
        if (scoreboardTask != null) {
            scoreboardTask.cancel();
            scoreboardTask = null;
        }
        tabScoreboardService.clear();
        for (UUID uuid : new ArrayList<>(bukkitScoreboardPlayers)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                EventCore.removeScoreboard(player);
            }
        }
        bukkitScoreboardPlayers.clear();
    }

    public void showScoreboard(final Player player) {
        Map<String, String> placeholders = gameScoreboardPlaceholders(player.getUniqueId());
        if (tabScoreboardService.isAvailable()) {
            bukkitScoreboardPlayers.remove(player.getUniqueId());
            // Always clear EventCore's board: TAB skips its sidebar if another plugin's scoreboard is still displayed.
            EventCore.removeScoreboard(player);
            tabScoreboardService.show(player,
                    renderTabText(player, SCOREBOARD_TITLE_KEY, placeholders),
                    renderTabLines(player, placeholders));
        } else {
            tabScoreboardService.remove(player);
            EventCore.showScoreboard(session.plugin(), player, SCOREBOARD_TITLE_KEY,
                    SCOREBOARD_LINE_KEYS, placeholders);
            bukkitScoreboardPlayers.add(player.getUniqueId());
        }
    }

    /** Lepas scoreboard pemain (mis. saat keluar dari server). */
    public void removeGameScoreboard(final Player player) {
        if (player == null) {
            return;
        }
        tabScoreboardService.remove(player);
        if (bukkitScoreboardPlayers.remove(player.getUniqueId()) && player.isOnline()) {
            EventCore.removeScoreboard(player);
        }
    }

    /** Dorong nilai placeholder tanpa render ulang untuk scoreboard Bukkit. */
    private void pushGameScoreboardPlaceholders() {
        boolean tabAvailable = tabScoreboardService.isAvailable();
        for (Player player : session.registry().onlineParticipants()) {
            UUID uuid = player.getUniqueId();
            Map<String, String> placeholders = gameScoreboardPlaceholders(uuid);
            if (tabAvailable) {
                if (bukkitScoreboardPlayers.remove(uuid)) {
                    EventCore.removeScoreboard(player);
                }
                tabScoreboardService.update(player,
                        renderTabText(player, SCOREBOARD_TITLE_KEY, placeholders),
                        renderTabLines(player, placeholders));
            } else {
                if (tabScoreboardService.hasScoreboard(uuid)) {
                    tabScoreboardService.remove(player);
                }
                if (bukkitScoreboardPlayers.contains(uuid)) {
                    EventCore.setScoreboardPlaceholders(player, placeholders);
                } else {
    showScoreboard(player);
                }
            }
        }
    }

    /** Perbarui placeholder lalu render langsung saat state berubah (event-driven). */
    public void updateGameScoreboards() {
        boolean tabAvailable = tabScoreboardService.isAvailable();
        for (Player player : session.registry().onlineParticipants()) {
            UUID uuid = player.getUniqueId();
            Map<String, String> placeholders = gameScoreboardPlaceholders(uuid);
            if (tabAvailable) {
                if (bukkitScoreboardPlayers.remove(uuid)) {
                    EventCore.removeScoreboard(player);
                }
                tabScoreboardService.update(player,
                        renderTabText(player, SCOREBOARD_TITLE_KEY, placeholders),
                        renderTabLines(player, placeholders));
            } else {
                if (tabScoreboardService.hasScoreboard(uuid)) {
                    tabScoreboardService.remove(player);
                }
                if (bukkitScoreboardPlayers.contains(uuid)) {
                    EventCore.updateScoreboardPlaceholders(player, placeholders);
                } else {
    showScoreboard(player);
                }
            }
        }
    }

    public void incrementKill(final UUID uuid) {
        killCounts.merge(uuid, 1, Integer::sum);
    }

    public int getKills(final UUID uuid) {
        return killCounts.getOrDefault(uuid, 0);
    }

    private Map<String, String> gameScoreboardPlaceholders(final UUID uuid) {
        RisingLavaParticipantRegistry registry = session.registry();
        int alive = registry.aliveCount();
        int eliminated = registry.eliminatedCount();
        RisingLavaParticipantRegistry.Participant viewer = registry.getParticipant(uuid);
        RisingLavaSession.State state = session.getState();
        boolean canRevive = viewer != null
                && !viewer.eliminated
                && !viewer.reviveUsed
                && (state == RisingLavaSession.State.PHASE1
                || state == RisingLavaSession.State.TRANSITION);
        String reviveStatus = session.plugin().getMessages().getRawMessage(
                canRevive ? "game.revive.available" : "game.revive.unavailable");
        return Map.of(
                "alive", String.valueOf(alive),
                "eliminated", String.valueOf(eliminated),
                "revive", reviveStatus,
                "kills", String.valueOf(killCounts.getOrDefault(uuid, 0)),
                "time_to_lava", formatEstimate(estimateSecondsToLava()),
                "time_to_border", formatEstimate(estimateSecondsToBorder()));
    }

    private String renderTabText(final Player player, final String key,
                                 final Map<String, String> placeholders) {
        String raw = session.plugin().getMessages().getRawMessage(key);
        String resolved = EventCore.resolvePlaceholders(player, raw);
        resolved = EventCore.setPlaceholders(player, resolved);
        return applyPlaceholders(resolved, placeholders);
    }

    private List<String> renderTabLines(final Player player,
                                        final Map<String, String> placeholders) {
        List<String> lines = new ArrayList<>(SCOREBOARD_LINE_KEYS.size());
        for (String key : SCOREBOARD_LINE_KEYS) {
            lines.add(renderTabText(player, key, placeholders));
        }
        return lines;
    }

    private static String escapeMiniMessage(final String value) {
        return EventCore.escapeMiniMessage(value);
    }

    /** Replace {@code <key>} tokens with literal, MiniMessage-safe values. */
    private static String applyPlaceholders(final String template,
                                            final Map<String, String> placeholders) {
        if (template == null || placeholders == null || placeholders.isEmpty()) {
            return template;
        }
        StringBuilder result = new StringBuilder(template.length());
        int index = 0;
        while (index < template.length()) {
            int open = template.indexOf('<', index);
            if (open < 0) {
                result.append(template, index, template.length());
                break;
            }
            result.append(template, index, open);
            if (open > 0 && template.charAt(open - 1) == '\\') {
                result.append('<');
                index = open + 1;
                continue;
            }
            int close = template.indexOf('>', open + 1);
            if (close < 0) {
                result.append(template, open, template.length());
                break;
            }
            String key = template.substring(open + 1, close);
            String value = placeholders.get(key);
            if (value != null) {
                result.append(escapeMiniMessage(value));
            } else {
                result.append(template, open, close + 1);
            }
            index = close + 1;
        }
        return result.toString();
    }

    private long estimateSecondsToLava() {
        RisingLavaSettings settings = session.settings();
        RisingLavaPhaseController phaseController = session.phaseController();
        RisingLavaSession.State state = session.getState();
        int stage = Math.max(1, settings.getStageSeconds());
        if (state == RisingLavaSession.State.PHASE1) {
            return phaseController.getPhase1SecondsRemaining()
                    + settings.getTransitionSeconds() + stage;
        }
        if (state == RisingLavaSession.State.TRANSITION) {
            long remaining = Math.max(0L,
                    (phaseController.getTransitionEndsAtMillis()
                            - System.currentTimeMillis() + 999L) / 1000L);
            return remaining + stage;
        }
        if (state == RisingLavaSession.State.PHASE2) {
            if (phaseController.getPhase2LavaStepsRemaining() <= 0) {
                return -1L;
            }
            long toNext = Math.max(0L,
                    (phaseController.getPhase2NextStageAtMillis()
                            - System.currentTimeMillis() + 999L) / 1000L);
            return phaseController.isPhase2NextIsLava() ? toNext : toNext + stage;
        }
        return -1L;
    }

    private long estimateSecondsToBorder() {
        RisingLavaSettings settings = session.settings();
        RisingLavaPhaseController phaseController = session.phaseController();
        RisingLavaSession.State state = session.getState();
        int stage = Math.max(1, settings.getStageSeconds());
        if (state == RisingLavaSession.State.PHASE1) {
            return phaseController.getPhase1SecondsRemaining()
                    + settings.getTransitionSeconds() + 2L * stage;
        }
        if (state == RisingLavaSession.State.TRANSITION) {
            long remaining = Math.max(0L,
                    (phaseController.getTransitionEndsAtMillis()
                            - System.currentTimeMillis() + 999L) / 1000L);
            return remaining + 2L * stage;
        }
        if (state == RisingLavaSession.State.PHASE2) {
            if (phaseController.getPhase2BorderStepsRemaining() <= 0) {
                return -1L;
            }
            long toNext = Math.max(0L,
                    (phaseController.getPhase2NextStageAtMillis()
                            - System.currentTimeMillis() + 999L) / 1000L);
            return phaseController.isPhase2NextIsLava() ? toNext + stage : toNext;
        }
        return -1L;
    }

    public static String formatEstimate(final long seconds) {
        if (seconds < 0L) {
            return "-";
        }
        long minutes = seconds / 60L;
        long remainingSeconds = seconds % 60L;
        return String.format(Locale.ROOT, "%d:%02d", minutes, remainingSeconds);
    }
}
