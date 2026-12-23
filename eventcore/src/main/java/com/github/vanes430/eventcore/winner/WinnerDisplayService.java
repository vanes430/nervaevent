package com.github.vanes430.eventcore.winner;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.command.CommandArguments;
import com.github.vanes430.eventcore.command.EventCommandContext;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.registration.EventMinigame;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the {@code /admineventcore winners} output: winners grouped per
 * match (most recent matches first, capped at
 * {@value #WINNERS_RECENT_MATCH_LIMIT} matches) using the keys from the
 * owner plugin's {@code messages.yml}.
 */
public final class WinnerDisplayService {

    /** Batas jumlah pertandingan terbaru yang ditampilkan oleh /admineventcore winners. */
    public static final int WINNERS_RECENT_MATCH_LIMIT = 10;

    private final EventCorePlugin eventCorePlugin;
    private final WinnerService winnerService;

    public WinnerDisplayService(final EventCorePlugin eventCorePlugin,
                                final WinnerService winnerService) {
        this.eventCorePlugin = eventCorePlugin;
        this.winnerService = winnerService;
    }

    /** Tampilkan pemenang untuk satu minigame, dikelompokkan per pertandingan (maksimal 10 pertandingan terbaru). */
    public void sendWinnerList(final EventCommandContext context,
                               final CommandArguments arguments) {
        String[] args = arguments.getRawArguments();
        if (args.length != 1 || args[0].isBlank()) {
            context.sendMessage("winners.usage");
            return;
        }

        EventMinigame minigame = EventMinigame.fromCommandName(args[0]);
        if (minigame == null) {
            context.sendMessage("winners.unknown-minigame", "input", args[0]);
            return;
        }
        String minigameFilter = minigame.getCommandName();

        List<WinnerRecord> winners = new ArrayList<>();
        for (WinnerRecord winner : winnerService.getWinners()) {
            if (winner.minigame().equalsIgnoreCase(minigameFilter)) {
                winners.add(winner);
            }
        }
        if (winners.isEmpty()) {
            context.sendMessage("winners.no-match");
            return;
        }

        Map<String, List<WinnerRecord>> matchGroups = new LinkedHashMap<>();
        for (WinnerRecord winner : winners) {
            String groupKey = winner.matchId() + "\u0000"
                    + winner.minigame().toLowerCase(Locale.ROOT) + "\u0000" + winner.mode();
            matchGroups.computeIfAbsent(groupKey, ignored -> new ArrayList<>()).add(winner);
        }
        List<List<WinnerRecord>> allMatches = new ArrayList<>(matchGroups.values());
        int totalMatches = allMatches.size();
        int shownMatches = Math.min(totalMatches, WINNERS_RECENT_MATCH_LIMIT);
        int skippedMatches = totalMatches - shownMatches;
        List<List<WinnerRecord>> recentMatches = allMatches.subList(skippedMatches, totalMatches);

        context.sendMessage("winners.header", "count", String.valueOf(winners.size()));
        if (skippedMatches > 0) {
            Map<String, String> limitPlaceholders = new LinkedHashMap<>();
            limitPlaceholders.put("shown", String.valueOf(shownMatches));
            limitPlaceholders.put("total", String.valueOf(totalMatches));
            limitPlaceholders.put("skipped", String.valueOf(skippedMatches));
            sendWinnerMessage(context.getSender(), "winners.limited", limitPlaceholders);
        }
        for (List<WinnerRecord> match : recentMatches) {
            sendMatchHeader(context.getSender(), match.get(0));
            for (WinnerRecord winner : match) {
                sendWinnerEntry(context.getSender(), winner);
            }
        }
        context.sendMessage("winners.footer");
    }

    /** Suggest only the required minigame argument; no suggestions after it. */
    public List<String> suggestWinnerMinigames(final EventCommandContext context,
                                               final String[] args) {
        if (args.length > 1) {
            return List.of();
        }

        String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        List<String> suggestions = new ArrayList<>();
        for (EventMinigame minigame : EventMinigame.values()) {
            if (minigame.getCommandName().startsWith(prefix)) {
                suggestions.add(minigame.getCommandName());
            }
        }
        return suggestions;
    }

    /** Kirim header pertandingan: minigame, mode, matchId, dan timestamp. */
    private void sendMatchHeader(final CommandSender sender, final WinnerRecord winner) {
        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put("minigame", minigameDisplayName(winner.minigame()));
        placeholders.put("mode", winner.mode().toUpperCase(Locale.ROOT));
        placeholders.put("match", winner.matchId());
        placeholders.put("timestamp", winner.timestamp());
        sendWinnerMessage(sender, "winners.match-header", placeholders);
    }

    /** Kirim satu baris pemenang, termasuk nama tim untuk mode team. */
    private void sendWinnerEntry(final CommandSender sender, final WinnerRecord winner) {
        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put("player", winner.playerName());
        placeholders.put("minigame", minigameDisplayName(winner.minigame()));
        placeholders.put("placement", winner.placement());
        placeholders.put("timestamp", winner.timestamp());
        placeholders.put("team", winner.teamName());
        String messageKey = "team".equals(winner.mode())
                ? "winners.team-entry" : "winners.entry";
        sendWinnerMessage(sender, messageKey, placeholders);
    }

    private String minigameDisplayName(final String minigame) {
        EventMinigame eventMinigame = EventMinigame.fromCommandName(minigame);
        return eventMinigame == null ? minigame : eventMinigame.getDisplayName();
    }

    /** Kirim pesan dengan placeholder yang sama untuk pemain dan console. */
    private void sendWinnerMessage(final CommandSender sender,
                                   final String key,
                                   final Map<String, String> placeholders) {
        MessageFile messages = eventCorePlugin.getMessageManager().getMessages(eventCorePlugin);
        if (sender instanceof Player player) {
            messages.sendMessage(player, key, placeholders);
            return;
        }
        TagResolver[] resolvers = placeholders.entrySet().stream()
                .map(entry -> Placeholder.unparsed(entry.getKey(), entry.getValue()))
                .toArray(TagResolver[]::new);
        sender.sendMessage(EventCore.parseMiniMessage(messages.getRawMessage(key), resolvers));
    }
}
