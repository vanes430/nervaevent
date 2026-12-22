package com.github.vanes430.eventcore.winner;

import java.util.UUID;

/**
 * Satu catatan pemenang event: nama pemain, UUID, minigame, peringkat
 * (1st/2nd/3rd), waktu kemenangan, mode, pertandingan, dan nama tim.
 */
public record WinnerRecord(String playerName,
                           UUID playerUuid,
                           String minigame,
                           String placement,
                           String timestamp,
                           String mode,
                           String matchId,
                           String teamName) {

    public static final String DEFAULT_MODE = "solo";
    public static final String DEFAULT_MATCH_ID = "legacy";
    public static final String DEFAULT_TEAM_NAME = "";

    /** Constructor lama untuk entri solo tanpa metadata pertandingan. */
    public WinnerRecord(String playerName,
                        UUID playerUuid,
                        String minigame,
                        String placement,
                        String timestamp) {
        this(playerName, playerUuid, minigame, placement, timestamp,
                DEFAULT_MODE, DEFAULT_MATCH_ID, DEFAULT_TEAM_NAME);
    }

    /**
     * Ubah peringkat angka menjadi teks bahasa Inggris (1st, 2nd, 3rd, 4th,
     * dst.). Dipakai saat menyimpan dan menampilkan peringkat pemenang.
     */
    public static String formatPlacement(final int placement) {
        if (placement <= 0) {
            return String.valueOf(placement);
        }
        int moduloHundred = placement % 100;
        if (moduloHundred >= 11 && moduloHundred <= 13) {
            return placement + "th";
        }
        return switch (placement % 10) {
            case 1 -> placement + "st";
            case 2 -> placement + "nd";
            case 3 -> placement + "rd";
            default -> placement + "th";
        };
    }
}
