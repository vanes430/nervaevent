package com.github.vanes430.eventcore.registration;

import java.util.Locale;
import com.github.vanes430.eventcore.winner.WinnerRecord;

/** The four minigames that can be opened for registration. */
public enum EventMinigame {

    RISINGLAVA("risinglava", "RisingLava", WinnerRecord.DEFAULT_MODE),
    PACMAN("pacman", "Pacman", WinnerRecord.DEFAULT_MODE),
    CAPTURETHEFLAG("capturetheflag", "CaptureTheFlag", "team"),
    PVPBATTLEGROUND("pvpbattleground", "PvPBattleGround", "team");

    private final String commandName;
    private final String displayName;
    private final String mode;

    EventMinigame(final String commandName, final String displayName, final String mode) {
        this.commandName = commandName;
        this.displayName = displayName;
        this.mode = mode;
    }

    /** Name used as the command argument, e.g. {@code risinglava}. */
    public String getCommandName() {
        return commandName;
    }

    /** Human-readable event name, e.g. {@code RisingLava}. */
    public String getDisplayName() {
        return displayName;
    }

    /** Gameplay mode locked for this minigame: {@code solo} or {@code team}. */
    public String getMode() {
        return mode;
    }

    /** Resolve from a command argument (case-insensitive), or null if unknown. */
    public static EventMinigame fromCommandName(final String input) {
        if (input == null) {
            return null;
        }
        String lowerInput = input.toLowerCase(Locale.ROOT);
        for (EventMinigame minigame : values()) {
            if (minigame.commandName.equals(lowerInput)) {
                return minigame;
            }
        }
        return null;
    }

    /** All command argument names, for tab completion. */
    public static String[] commandNames() {
        EventMinigame[] values = values();
        String[] names = new String[values.length];
        for (int index = 0; index < values.length; index++) {
            names[index] = values[index].commandName;
        }
        return names;
    }
}
