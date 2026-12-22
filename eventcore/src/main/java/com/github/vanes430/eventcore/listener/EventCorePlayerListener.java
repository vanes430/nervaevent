package com.github.vanes430.eventcore.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.registration.RegistrationManager;

/**
 * EventCore listener: a registered player who disconnects while the event is
 * preparing or counting down is treated as not registered (pruned), matching
 * the offline prune at the beginning of {@code /admineventcore start}.
 */
public final class EventCorePlayerListener implements Listener {

    private final RegistrationManager registrationManager;

    public EventCorePlayerListener(final RegistrationManager registrationManager) {
        this.registrationManager = registrationManager;
    }

    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent event) {
        registrationManager.handlePlayerQuit(event.getPlayer());
    }
}
