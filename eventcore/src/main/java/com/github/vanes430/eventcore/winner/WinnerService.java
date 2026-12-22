package com.github.vanes430.eventcore.winner;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.registration.EventMinigame;

/**
 * Layanan pencatatan pemenang event. Data disimpan secara permanen di
 * {@code plugins/EventCore/winners.yml} agar tetap ada setelah server restart.
 */
public final class WinnerService {

    private static final String FILE_NAME = "winners.yml";
    private static final String ROOT_KEY = "winners";

    private final EventCorePlugin eventCorePlugin;
    private final ZoneId zoneId;
    private final DateTimeFormatter timestampFormatter;
    private final List<WinnerRecord> winners = new ArrayList<>();

    public WinnerService(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
        this.zoneId = resolveZoneId();
        this.timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        load();
    }

    /** Zona waktu dari config.yml (time.zone), jatuh ke zona sistem bila tidak valid. */
    private ZoneId resolveZoneId() {
        String configuredZone = eventCorePlugin.getConfig().getString("time.zone");
        if (configuredZone == null || configuredZone.isBlank()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(configuredZone);
        } catch (DateTimeException exception) {
            return ZoneId.systemDefault();
        }
    }

    /** Muat semua pemenang dari winners.yml (file kosong/tidak ada = daftar kosong). */
    private void load() {
        FileConfiguration configuration =
                eventCorePlugin.getConfigService().loadYamlFile(eventCorePlugin, FILE_NAME);
        List<Map<?, ?>> entries = configuration.getMapList(ROOT_KEY);
        synchronized (winners) {
            winners.clear();
            for (Map<?, ?> entry : entries) {
                if (entry == null) {
                    continue;
                }
                String playerName = stringValue(entry.get("player"));
                String minigame = stringValue(entry.get("minigame"));
                if (playerName == null || minigame == null) {
                    continue;
                }
                UUID playerUuid = parseUuid(stringValue(entry.get("uuid")));
                String placement = stringValue(entry.get("placement"));
                if (placement == null) {
                    placement = WinnerRecord.formatPlacement(1);
                }
                String timestamp = stringValue(entry.get("timestamp"));
                if (timestamp == null) {
                    timestamp = "-";
                }
                String mode = resolveLockedMode(minigame, stringValue(entry.get("mode")));
                String matchId = stringValue(entry.get("match-id"));
                if (matchId == null) {
                    matchId = WinnerRecord.DEFAULT_MATCH_ID;
                }
                String teamName = stringValue(entry.get("team"));
                if (teamName == null || WinnerRecord.DEFAULT_MODE.equals(mode)) {
                    teamName = WinnerRecord.DEFAULT_TEAM_NAME;
                }
                winners.add(new WinnerRecord(
                        playerName, playerUuid, minigame, placement, timestamp,
                        mode, matchId, teamName));
            }
        }
    }

    /** Catat pemenang dengan metadata pertandingan default; mode mengikuti minigame. */
    public void recordWinner(final String minigame,
                             final UUID playerUuid,
                             final String playerName,
                             final String placement) {
        recordWinner(minigame, playerUuid, playerName, placement,
                WinnerRecord.DEFAULT_MODE, WinnerRecord.DEFAULT_MATCH_ID,
                WinnerRecord.DEFAULT_TEAM_NAME);
    }

    /**
     * Catat satu pemenang event lalu simpan langsung ke winners.yml.
     *
     * @param minigame   nama perintah minigame, mis. {@code risinglava}
     * @param playerUuid UUID pemain pemenang
     * @param playerName nama pemain pemenang
     * @param placement  peringkat dalam format 1st/2nd/3rd
     * @param mode       mode lama, diabaikan karena mode ditentukan oleh minigame
     * @param matchId    identitas pertandingan
     * @param teamName   nama tim, kosong untuk mode solo
     */
    public void recordWinner(final String minigame,
                             final UUID playerUuid,
                             final String playerName,
                             final String placement,
                             final String mode,
                             final String matchId,
                             final String teamName) {
        String normalizedMode = resolveLockedMode(minigame, mode);
        String normalizedMatchId = matchId == null || matchId.isBlank()
                ? WinnerRecord.DEFAULT_MATCH_ID : matchId.trim();
        String normalizedTeamName = WinnerRecord.DEFAULT_MODE.equals(normalizedMode) || teamName == null
                ? WinnerRecord.DEFAULT_TEAM_NAME : teamName;
        String timestamp = ZonedDateTime.now(zoneId).format(timestampFormatter);
        WinnerRecord record = new WinnerRecord(
                playerName, playerUuid, minigame, placement, timestamp,
                normalizedMode, normalizedMatchId, normalizedTeamName);
        synchronized (winners) {
            winners.add(record);
            save();
        }
    }

    /** Salinan semua pemenang yang tercatat, urut sesuai waktu pencatatan. */
    public List<WinnerRecord> getWinners() {
        synchronized (winners) {
            return List.copyOf(winners);
        }
    }

    /** Tulis seluruh daftar pemenang ke winners.yml. */
    private void save() {
        YamlConfiguration configuration = new YamlConfiguration();
        List<Map<String, Object>> entries = new ArrayList<>();
        for (WinnerRecord winner : winners) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("player", winner.playerName());
            entry.put("uuid", winner.playerUuid() == null ? "" : winner.playerUuid().toString());
            entry.put("minigame", winner.minigame());
            entry.put("placement", winner.placement());
            entry.put("timestamp", winner.timestamp());
            entry.put("mode", winner.mode());
            entry.put("match-id", winner.matchId());
            entry.put("team", winner.teamName());
            entries.add(entry);
        }
        configuration.set(ROOT_KEY, entries);
        eventCorePlugin.getConfigService().saveYamlFile(eventCorePlugin, FILE_NAME, configuration);
    }

    /** Minigame yang dikenal selalu memakai mode gameplay yang sudah dikunci. */
    private static String resolveLockedMode(final String minigame, final String requestedMode) {
        EventMinigame eventMinigame = EventMinigame.fromCommandName(minigame);
        return eventMinigame == null ? normalizeMode(requestedMode) : eventMinigame.getMode();
    }

    private static String normalizeMode(final String mode) {
        if (mode != null && "team".equalsIgnoreCase(mode.trim())) {
            return "team";
        }
        return WinnerRecord.DEFAULT_MODE;
    }

    private static String stringValue(final Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? null : text;
    }

    private static UUID parseUuid(final String rawUuid) {
        if (rawUuid == null) {
            return new UUID(0L, 0L);
        }
        try {
            return UUID.fromString(rawUuid);
        } catch (IllegalArgumentException exception) {
            return new UUID(0L, 0L);
        }
    }
}
