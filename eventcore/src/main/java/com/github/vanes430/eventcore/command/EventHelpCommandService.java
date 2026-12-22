package com.github.vanes430.eventcore.command;

import org.bukkit.entity.Player;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.eventcore.registration.RegistrationManager;

/**
 * Handler subcommand {@code /event help}: menampilkan daftar semua
 * subcommand {@code /event} beserta fungsinya dalam bahasa Indonesia.
 */
public final class EventHelpCommandService {

    private final EventCorePlugin eventCorePlugin;

    public EventHelpCommandService(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
    }

    /** Eksekusi {@code /event help}. */
    public void execute(final EventCommandContext context, final CommandArguments arguments) {
        RegistrationManager registrationManager = eventCorePlugin.getRegistrationManager();
        context.sendMessage("help.header");
        sendEventStatus(context, registrationManager);
        sendPlayerStatus(context, registrationManager);

        context.sendMessage("help.section-registration");
        context.sendMessage("help.command-daftar");

        context.sendMessage("help.section-team");
        context.sendMessage("help.command-team-open");
        context.sendMessage("help.command-team-join");
        context.sendMessage("help.command-team-leave");
        context.sendMessage("help.command-team-list");

        context.sendMessage("help.section-spectator");
        context.sendMessage("help.command-spectator-join");
        context.sendMessage("help.command-spectator-leave");

        context.sendMessage("help.section-other");
        context.sendMessage("help.command-help");
        context.sendMessage("help.footer");
    }

    /** Status pendaftaran event yang sedang berjalan. */
    private void sendEventStatus(final EventCommandContext context,
                                 final RegistrationManager registrationManager) {
        if (!registrationManager.isOpen()) {
            context.sendMessage("help.status-closed");
            return;
        }
        EventMinigame activeMinigame = registrationManager.getActiveMinigame();
        context.sendMessage("help.status-open", "event",
                activeMinigame == null ? "-" : activeMinigame.getDisplayName());
    }

    /** Status pendaftaran pemain yang menjalankan perintah (khusus player). */
    private void sendPlayerStatus(final EventCommandContext context,
                                  final RegistrationManager registrationManager) {
        Player player = context.getPlayer();
        if (player == null) {
            return;
        }
        if (registrationManager.isRegistered(player)) {
            context.sendMessage("help.status-registered");
        } else {
            context.sendMessage("help.status-not-registered");
        }
    }
}
