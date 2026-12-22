package com.github.vanes430.pvpbattleground.ui;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.placeholder.EventPlaceholderExpansion;
import com.github.vanes430.eventcore.ui.EventTabScoreboardService;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.combat.PvPBattlegroundParticipantRegistry;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;

/** Sidebar scoreboard: teams, living members, teams left, kills, revive, and border. */
public final class PvPBattlegroundScoreboardService {

    private static final String SCOREBOARD_TITLE_KEY = "game.scoreboard.title";
    private static final String TEAM_LINE_FORMAT_KEY = "game.scoreboard.team-line";
    private static final String TEAM_LINE_ELIMINATED_FORMAT_KEY =
            "game.scoreboard.team-line-eliminated";
    private static final String TEAM_LINE_KEY_PREFIX = "game.scoreboard.team-line-";
    private static final String PLACEHOLDER_IDENTIFIER = "pvpbattleground";
    private static final String PLACEHOLDER_TEAM_LINE_PREFIX = "team_line_";
    private static final int MAX_TEAM_LINES = 8;
    private static final String DEFAULT_TEAM_LINE =
            "<team_color><team_name> <gray>(<alive>/<total> hidup)</gray>";
    private static final String DEFAULT_TEAM_LINE_ELIMINATED =
            "<team_color><team_name> <red>(gugur)</red>";
    private static final List<String> BASE_LINE_KEYS = List.of(
            "game.scoreboard.line-1",
            "game.scoreboard.line-2",
            "game.scoreboard.line-3",
            "game.scoreboard.line-4",
            "game.scoreboard.line-5",
            "game.scoreboard.line-6",
            "game.scoreboard.line-7");

    private final PvPBattlegroundSession session;
    private final EventTabScoreboardService tabScoreboardService;
    private final Map<UUID, Integer> killCounts = new ConcurrentHashMap<>();
    private final Set<UUID> shownPlayers = ConcurrentHashMap.newKeySet();
    private BukkitTask refreshTask;

    public PvPBattlegroundScoreboardService(final PvPBattlegroundSession session) {
        this.session = session;
        this.tabScoreboardService = new EventTabScoreboardService(
                session.plugin(), "pvpbattleground",
                () -> session.settings().getTab().enabled()
                        && session.settings().getTab().scoreboardEnabled());
    }

    /** Ekspansi PlaceholderAPI untuk baris tim di scoreboard (mendukung warna MiniMessage). */
    public static EventPlaceholderExpansion createTeamLineExpansion() {
        return new EventPlaceholderExpansion() {
            @Override
            public String getIdentifier() {
                return PLACEHOLDER_IDENTIFIER;
            }

            @Override
            public String getAuthor() {
                return "vanes430";
            }

            @Override
            public String getVersion() {
                return "0.1.0";
            }

            @Override
            public boolean persist() {
                return false;
            }

            @Override
            public String onRequest(final OfflinePlayer player, final String parameters) {
                if (parameters == null || !parameters.startsWith(PLACEHOLDER_TEAM_LINE_PREFIX)) {
                    return null;
                }
                int slot;
                try {
                    slot = Integer.parseInt(parameters.substring(PLACEHOLDER_TEAM_LINE_PREFIX.length()));
                } catch (NumberFormatException ignored) {
                    return null;
                }
                return teamLine(slot);
            }
        };
    }

    private static String teamLine(final int slot) {
        PvPBattleGroundPlugin plugin = PvPBattleGroundPlugin.getInstance();
        if (plugin == null || slot < 1) {
            return "";
        }
        PvPBattlegroundSession currentSession = plugin.getSession();
        if (currentSession == null || !currentSession.isRunning()) {
            return "";
        }
        PvPBattlegroundParticipantRegistry registry = currentSession.registry();
        List<PvPBattlegroundTeam> teams = registry.teams();
        if (slot > teams.size()) {
            return "";
        }
        PvPBattlegroundTeam team = teams.get(slot - 1);
        int alive = registry.teamAliveCount(team);
        int total = team.size();
        String key = team.isEliminated()
                ? TEAM_LINE_ELIMINATED_FORMAT_KEY : TEAM_LINE_FORMAT_KEY;
        String fallback = team.isEliminated()
                ? DEFAULT_TEAM_LINE_ELIMINATED : DEFAULT_TEAM_LINE;
        String format = plugin.getMessages().getRawMessage(key);
        if (key.equals(format)) {
            format = fallback;
        }
        String colorTag = "<" + team.getColor().name().toLowerCase(Locale.ROOT) + ">";
        return format
                .replace("<team_color>", colorTag)
                .replace("<team_name>", escapeMiniMessage(team.getName()))
                .replace("<alive>", String.valueOf(alive))
                .replace("<total>", String.valueOf(total));
    }

    private static String escapeMiniMessage(final String value) {
        return EventCore.escapeMiniMessage(value);
    }

    public void reset() {
        killCounts.clear();
    }

    public void start() {
        refreshTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), () -> {
            if (!session.isRunning()) {
                return;
            }
            pushPlaceholders();
        }, 20L, 20L);
    }

    public void stop() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
        tabScoreboardService.clear();
        for (UUID uuid : new ArrayList<>(shownPlayers)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                EventCore.removeScoreboard(player);
            }
        }
        shownPlayers.clear();
    }

    public void showScoreboard(final Player player) {
        Map<String, String> placeholders = placeholders(player.getUniqueId());
        if (tabScoreboardService.isAvailable()) {
            shownPlayers.remove(player.getUniqueId());
            // Always clear EventCore's board: TAB skips its sidebar if another plugin's scoreboard is still displayed.
            EventCore.removeScoreboard(player);
            tabScoreboardService.show(player,
                    renderTabText(player, SCOREBOARD_TITLE_KEY, placeholders),
                    renderTabLines(player, placeholders));
        } else {
            tabScoreboardService.remove(player);
            EventCore.showScoreboard(session.plugin(), player, SCOREBOARD_TITLE_KEY,
                    scoreboardLineKeys(), placeholders);
            shownPlayers.add(player.getUniqueId());
        }
    }

    public void removeScoreboard(final Player player) {
        if (player == null) {
            return;
        }
        tabScoreboardService.remove(player);
        shownPlayers.remove(player.getUniqueId());
        if (player.isOnline()) {
            EventCore.removeScoreboard(player);
        }
    }

    public void updateScoreboards() {
        boolean tabAvailable = tabScoreboardService.isAvailable();
        for (Player player : session.registry().onlineParticipants()) {
            UUID uuid = player.getUniqueId();
            Map<String, String> placeholders = placeholders(uuid);
            if (tabAvailable) {
                if (shownPlayers.remove(uuid)) {
                    EventCore.removeScoreboard(player);
                }
                tabScoreboardService.update(player,
                        renderTabText(player, SCOREBOARD_TITLE_KEY, placeholders),
                        renderTabLines(player, placeholders));
            } else {
                if (tabScoreboardService.hasScoreboard(uuid)) {
                    tabScoreboardService.remove(player);
                }
                if (shownPlayers.contains(uuid)) {
                    EventCore.updateScoreboardPlaceholders(player, placeholders);
                } else {
                    showScoreboard(player);
                }
            }
        }
    }

    private void pushPlaceholders() {
        boolean tabAvailable = tabScoreboardService.isAvailable();
        for (Player player : session.registry().onlineParticipants()) {
            UUID uuid = player.getUniqueId();
            Map<String, String> placeholders = placeholders(uuid);
            if (tabAvailable) {
                if (shownPlayers.remove(uuid)) {
                    EventCore.removeScoreboard(player);
                }
                tabScoreboardService.update(player,
                        renderTabText(player, SCOREBOARD_TITLE_KEY, placeholders),
                        renderTabLines(player, placeholders));
            } else {
                if (tabScoreboardService.hasScoreboard(uuid)) {
                    tabScoreboardService.remove(player);
                }
                if (shownPlayers.contains(uuid)) {
                    EventCore.setScoreboardPlaceholders(player, placeholders);
                } else {
                    showScoreboard(player);
                }
            }
        }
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
        List<String> lineKeys = scoreboardLineKeys();
        List<String> lines = new ArrayList<>(lineKeys.size());
        for (String key : lineKeys) {
            lines.add(renderTabText(player, key, placeholders));
        }
        return lines;
    }

    /** Ganti {@code <key>} satu kali lintas teks dengan nilai literal (aman MiniMessage). */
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

    public void incrementKill(final UUID uuid) {
        killCounts.merge(uuid, 1, Integer::sum);
    }

    public int getKills(final UUID uuid) {
        return killCounts.getOrDefault(uuid, 0);
    }

    private List<String> scoreboardLineKeys() {
        List<String> lineKeys = new ArrayList<>(BASE_LINE_KEYS);
        if (!session.plugin().getConfiguration()
                .getBoolean("scoreboard.show-teams", true)) {
            return lineKeys;
        }
        int maxTeams = session.plugin().getConfiguration()
                .getInt("scoreboard.max-teams-shown", MAX_TEAM_LINES);
        maxTeams = Math.max(1, Math.min(MAX_TEAM_LINES, maxTeams));
        int teamCount = Math.min(session.registry().teams().size(), maxTeams);
        for (int slot = 1; slot <= teamCount; slot++) {
            lineKeys.add(TEAM_LINE_KEY_PREFIX + slot);
        }
        return lineKeys;
    }

    private Map<String, String> placeholders(final UUID viewerUuid) {
        PvPBattlegroundParticipantRegistry registry = session.registry();
        PvPBattlegroundParticipantRegistry.Participant viewer = registry.getParticipant(viewerUuid);
        PvPBattlegroundTeam team = viewer == null ? null : viewer.team;
        int alive = team == null ? 0 : registry.teamAliveCount(team);
        int teamsLeft = registry.teamsLeft();
        boolean reviveAvailable = session.settings().isReviveEnabled()
                && registry.hasReviveAvailable(viewerUuid);
        String reviveStatus = session.plugin().getMessages().getRawMessage(
                reviveAvailable ? "game.revive.available" : "game.revive.unavailable");
        double borderSize = session.world().getWorldBorder().getSize();
        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put("team", team == null
                ? session.plugin().getMessages().getRawMessage("game.scoreboard.no-team")
                : team.getName());
        placeholders.put("alive", String.valueOf(alive));
        placeholders.put("teams_left", String.valueOf(teamsLeft));
        placeholders.put("kills", String.valueOf(getKills(viewerUuid)));
        placeholders.put("revive", reviveStatus);
        placeholders.put("border", String.valueOf((int) Math.ceil(borderSize)));
        return placeholders;
    }
}
