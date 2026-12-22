package com.github.vanes430.pvpbattleground.team;

import com.github.vanes430.eventcore.command.CommandArguments;
import com.github.vanes430.eventcore.command.EventCommandContext;
import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;

/** Handler subcommand {@code /event team open|join|leave|list}. */
public final class PvPBattlegroundTeamCommandService {

    private final PvPBattleGroundPlugin plugin;
    private final PvPBattlegroundTeamService teamService;

    public PvPBattlegroundTeamCommandService(final PvPBattleGroundPlugin plugin,
                                              final PvPBattlegroundTeamService teamService) {
        this.plugin = plugin;
        this.teamService = teamService;
    }

    /** Eksekusi {@code /event team <subcommand>}. */
    public void execute(final EventCommandContext context, final CommandArguments arguments) {
        if (!context.requirePlayer()) {
            return;
        }
        Player player = context.getPlayer();
        if (arguments.isEmpty()) {
            plugin.getMessages().sendMessage(player, "team.usage");
            return;
        }
        String subcommand = arguments.getString(0, "").toLowerCase(Locale.ROOT);
        switch (subcommand) {
            case "open" -> openTeam(context, player);
            case "join" -> joinTeam(context, player, joinRemaining(arguments, 1));
            case "leave" -> leaveTeam(context, player);
            case "list" -> listTeams(context, player);
            default -> plugin.getMessages().sendMessage(player, "team.unknown-subcommand",
                    "input", arguments.getString(0, ""));
        }
    }

    /** Gabungkan argumen mulai {@code startIndex} sebagai nama/nomor tim yang dicari. */
    private static String joinRemaining(final CommandArguments arguments, final int startIndex) {
        String[] rawArguments = arguments.getRawArguments();
        if (rawArguments.length <= startIndex) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        for (int index = startIndex; index < rawArguments.length; index++) {
            if (index > startIndex) {
                builder.append(' ');
            }
            builder.append(rawArguments[index]);
        }
        String joined = builder.toString().trim();
        return joined.isEmpty() ? null : joined;
    }

    /** Saran tab completion untuk {@code /event team ...}. */
    public List<String> suggest(final EventCommandContext context, final String[] args) {
        Player player = context.getPlayer();
        if (player == null) {
            return List.of();
        }
        if (args.length <= 1) {
            String prefix = args.length == 1 && args[0] != null
                    ? args[0].toLowerCase(Locale.ROOT) : "";
            List<String> candidates = new ArrayList<>();
            if (teamService.getTeamOf(player) != null) {
                // Sudah punya tim: hanya bisa keluar atau melihat daftar tim.
                candidates.add("leave");
                candidates.add("list");
            } else {
                // Belum punya tim: buka tim bila terdaftar & belum terkunci.
                if (EventCore.isPlayerRegistered(player) && !teamService.isLocked()) {
                    candidates.add("open");
                }
                if (EventCore.isPlayerRegistered(player) && canJoinAnyTeam()) {
                    candidates.add("join");
                }
                candidates.add("list");
            }
            List<String> suggestions = new ArrayList<>();
            for (String candidate : candidates) {
                if (candidate.startsWith(prefix)) {
                    suggestions.add(candidate);
                }
            }
            return suggestions;
        }
        if (args[0] != null && args[0].equalsIgnoreCase("join")) {
            if (!EventCore.isPlayerRegistered(player)
                    || teamService.getTeamOf(player) != null
                    || teamService.isLocked()) {
                return List.of();
            }
            if (args.length > 2) {
                return List.of();
            }
            String prefix = args.length == 2 && args[1] != null
                    ? args[1].toLowerCase(Locale.ROOT) : "";
            int teamSize = plugin.getSettings().getTeamSize();
            List<String> suggestions = new ArrayList<>();
            for (PvPBattlegroundTeam team : teamService.allTeams()) {
                if (team.size() >= teamSize) {
                    continue;
                }
                String teamName = team.getName();
                if (teamName.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    suggestions.add(teamName);
                }
            }
            return suggestions;
        }
        return List.of();
    }

    /** Benar bila pemain bisa bergabung ke minimal satu tim yang belum penuh. */
    private boolean canJoinAnyTeam() {
        if (teamService.isLocked()) {
            return false;
        }
        int teamSize = plugin.getSettings().getTeamSize();
        for (PvPBattlegroundTeam team : teamService.allTeams()) {
            if (team.size() < teamSize) {
                return true;
            }
        }
        return false;
    }

    /** Buka tim baru; nama tim berupa nomor terkecil yang belum dipakai. */
    private void openTeam(final EventCommandContext context, final Player player) {
        if (!requireRegistered(context, player)) {
            return;
        }
        // Argumen tambahan diabaikan; nama tim dialokasikan otomatis.
        PvPBattlegroundTeamService.TeamActionResult result = teamService.createTeam(player);
        switch (result) {
            case SUCCESS -> {
                PvPBattlegroundTeam team = teamService.getTeamOf(player);
                plugin.getMessages().sendMessage(player, "team.created",
                        "team", team == null ? "" : team.getName());
            }
            case LOCKED -> plugin.getMessages().sendMessage(player, "team.locked");
            case ALREADY_IN_TEAM -> plugin.getMessages().sendMessage(player, "team.already-in-team");
            default -> plugin.getMessages().sendMessage(player, "team.usage");
        }
    }

    private void joinTeam(final EventCommandContext context, final Player player, final String teamName) {
        if (!requireRegistered(context, player)) {
            return;
        }
        if (teamName == null || teamName.isBlank()) {
            plugin.getMessages().sendMessage(player, "team.usage");
            return;
        }
        PvPBattlegroundTeamService.TeamActionResult result = teamService.joinTeam(player, teamName);
        switch (result) {
            case SUCCESS -> plugin.getMessages().sendMessage(player, "team.joined",
                    "team", teamName.trim());
            case LOCKED -> plugin.getMessages().sendMessage(player, "team.locked");
            case ALREADY_IN_TEAM -> plugin.getMessages().sendMessage(player, "team.already-in-team");
            case TEAM_NOT_FOUND -> plugin.getMessages().sendMessage(player, "team.team-not-found",
                    "team", teamName.trim());
            case TEAM_FULL -> plugin.getMessages().sendMessage(player, "team.team-full", Map.of(
                    "team", teamName.trim(),
                    "max", String.valueOf(plugin.getSettings().getTeamSize())));
            default -> plugin.getMessages().sendMessage(player, "team.usage");
        }
    }

    private void leaveTeam(final EventCommandContext context, final Player player) {
        PvPBattlegroundTeam teamBefore = teamService.getTeamOf(player);
        boolean wasLeader = teamBefore != null && player.getUniqueId().equals(teamBefore.getLeader());
        PvPBattlegroundTeamService.TeamActionResult result = teamService.leaveTeam(player);
        switch (result) {
            case SUCCESS -> {
                plugin.getMessages().sendMessage(player, "team.left");
                if (wasLeader && teamBefore != null && !teamBefore.isEmpty()) {
                    Player newLeader = Bukkit.getPlayer(teamBefore.getLeader());
                    if (newLeader != null && newLeader.isOnline()) {
                        plugin.getMessages().sendMessage(newLeader, "team.leader-changed",
                                "team", teamBefore.getName());
                    }
                }
            }
            case LOCKED -> plugin.getMessages().sendMessage(player, "team.locked");
            case NOT_IN_TEAM -> plugin.getMessages().sendMessage(player, "team.not-in-team");
            default -> plugin.getMessages().sendMessage(player, "team.usage");
        }
    }

    private void listTeams(final EventCommandContext context, final Player player) {
        plugin.getMessages().sendMessage(player, "team.list.header");
        if (teamService.allTeams().isEmpty()) {
            plugin.getMessages().sendMessage(player, "team.list.empty");
        } else {
            for (PvPBattlegroundTeam team : teamService.allTeams()) {
                List<String> memberNames = new ArrayList<>();
                for (java.util.UUID member : team.getMembers()) {
                    String name = Bukkit.getOfflinePlayer(member).getName();
                    memberNames.add(name == null ? member.toString() : name);
                }
                plugin.getMessages().sendMessage(player, "team.list.entry", Map.of(
                        "team", team.getName(),
                        "size", String.valueOf(team.size()),
                        "max", String.valueOf(plugin.getSettings().getTeamSize()),
                        "members", String.join(", ", memberNames)));
            }
        }
        plugin.getMessages().sendMessage(player, "team.list.unassigned",
                "count", String.valueOf(teamService.unassignedRegisteredCount(Bukkit.getOnlinePlayers())));
    }

    private boolean requireRegistered(final EventCommandContext context, final Player player) {
        if (EventCore.isPlayerRegistered(player)) {
            return true;
        }
        plugin.getMessages().sendMessage(player, "team.not-registered");
        return false;
    }
}
