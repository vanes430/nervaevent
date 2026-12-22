package com.github.vanes430.pvpbattleground.spectator;

import com.github.vanes430.eventcore.command.CommandArguments;
import com.github.vanes430.eventcore.command.EventCommandContext;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;

/**
 * Handler subcommand {@code /event spectator [leave]}: pemain non-peserta
 * masuk sebagai spectator saat event berjalan dan ditembakkan ke lokasi
 * pemain hidup acak di arena.
 */
public final class PvPBattlegroundSpectatorCommandService {

    private final PvPBattleGroundPlugin plugin;

    public PvPBattlegroundSpectatorCommandService(final PvPBattleGroundPlugin plugin) {
        this.plugin = plugin;
    }

    /** Eksekusi {@code /event spectator [leave]}. */
    public void execute(final EventCommandContext context, final CommandArguments arguments) {
        if (!context.requirePlayer()) {
            return;
        }
        Player player = context.getPlayer();
        if (isSpectatorDisabledWithoutFloodgate(player)) {
            return;
        }
        String subcommand = arguments.isEmpty()
                ? "" : arguments.getString(0, "").toLowerCase(Locale.ROOT);
        switch (subcommand) {
            case "", "join" -> joinSpectator(player);
            case "leave" -> leaveSpectator(player);
            default -> plugin.getMessages().sendMessage(player, "game.spectator.usage");
        }
    }

    /** Saran tab completion untuk {@code /event spectator ...}. */
    public List<String> suggest(final EventCommandContext context, final String[] args) {
        if (args.length > 1) {
            return List.of();
        }
        if (plugin.getSettings().isSpectatorRequireFloodgate()
                && !PvPBattlegroundSession.isFloodgateAvailable()) {
            return List.of();
        }
        Player player = context.getPlayer();
        if (player == null) {
            return List.of();
        }
        String prefix = args.length == 1 && args[0] != null
                ? args[0].toLowerCase(Locale.ROOT) : "";
        List<String> candidates = new ArrayList<>();
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null && session.isRunning()) {
            if (session.isSpectator(player)) {
                candidates.add("leave");
            } else if (session.checkSpectatorJoin(player)
                    == PvPBattlegroundSession.SpectatorResult.SpectatorStatus.SUCCESS) {
                candidates.add("join");
            }
        }
        List<String> suggestions = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate.startsWith(prefix)) {
                suggestions.add(candidate);
            }
        }
        return suggestions;
    }

    /** Perintah spectator dinonaktifkan bila Floodgate wajib tetapi tidak tersedia. */
    private boolean isSpectatorDisabledWithoutFloodgate(final Player player) {
        if (plugin.getSettings().isSpectatorRequireFloodgate()
                && !PvPBattlegroundSession.isFloodgateAvailable()) {
            plugin.getMessages().sendMessage(player, "game.spectator.floodgate-required");
            return true;
        }
        return false;
    }

    private void joinSpectator(final Player player) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session == null) {
            plugin.getMessages().sendMessage(player, "game.spectator.event-not-running");
            return;
        }
        PvPBattlegroundSession.SpectatorResult result = session.joinSpectator(player);
        switch (result.status()) {
            case SUCCESS -> {
                plugin.getMessages().sendMessage(player, "game.spectator.joined");
                if (result.target() != null) {
                    plugin.getMessages().sendMessage(player, "game.spectator.target",
                            "player", result.target().getName());
                }
            }
            case EVENT_NOT_RUNNING -> plugin.getMessages().sendMessage(player,
                    "game.spectator.event-not-running");
            case ALREADY_IN_EVENT -> plugin.getMessages().sendMessage(player,
                    "game.spectator.already-in-event");
            case DISABLED -> plugin.getMessages().sendMessage(player, "game.spectator.disabled");
            case FULL -> plugin.getMessages().sendMessage(player, "game.spectator.full",
                    "max", String.valueOf(plugin.getSettings().getSpectatorMaxCount()));
            case NO_TARGET -> plugin.getMessages().sendMessage(player,
                    "game.spectator.no-target");
            case NOT_SPECTATING -> plugin.getMessages().sendMessage(player,
                    "game.spectator.not-spectating");
            case FLOODGATE_DENIED -> plugin.getMessages().sendMessage(player,
                    "game.spectator.floodgate-denied");
            case FLOODGATE_REQUIRED -> plugin.getMessages().sendMessage(player,
                    "game.spectator.floodgate-required");
        }
    }

    private void leaveSpectator(final Player player) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session == null) {
            plugin.getMessages().sendMessage(player, "game.spectator.event-not-running");
            return;
        }
        PvPBattlegroundSession.SpectatorResult result = session.leaveSpectator(player);
        switch (result.status()) {
            case SUCCESS -> plugin.getMessages().sendMessage(player, "game.spectator.left");
            case EVENT_NOT_RUNNING -> plugin.getMessages().sendMessage(player,
                    "game.spectator.event-not-running");
            case NOT_SPECTATING -> plugin.getMessages().sendMessage(player,
                    "game.spectator.not-spectating");
            default -> plugin.getMessages().sendMessage(player, "game.spectator.usage");
        }
    }
}
