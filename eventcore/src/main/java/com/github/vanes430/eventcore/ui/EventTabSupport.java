package com.github.vanes430.eventcore.ui;

import me.neznamy.tab.api.TabAPI;
import me.neznamy.tab.api.TabPlayer;
import org.bukkit.entity.Player;
import com.github.vanes430.eventcore.EventCore;

/**
 * Shared TAB-API safety helpers used by EventCore's optional TAB boss bar
 * and scoreboard integrations.
 * <p>
 * Every call into TAB is wrapped in {@code try/catch (RuntimeException | LinkageError)}
 * because TAB can be absent, disabled mid-session, or reloaded while
 * {@link TabAPI#getInstance()} is transiently unavailable.
 */
public final class EventTabSupport {

    private EventTabSupport() {
    }

    /**
     * Resolve the loaded TAB player for a Bukkit player, or {@code null} when
     * TAB is unavailable, the player is offline, or TAB has not finished
     * loading the player yet.
     *
     * @param api    TAB API instance, may be {@code null}
     * @param player Bukkit player, may be {@code null}
     * @return the loaded {@link TabPlayer}, or {@code null} when unavailable
     */
    public static TabPlayer loadedTabPlayer(final TabAPI api, final Player player) {
        if (api == null || player == null || !player.isOnline()) {
            return null;
        }
        try {
            TabPlayer tabPlayer = api.getPlayer(player.getUniqueId());
            if (tabPlayer == null || !tabPlayer.isLoaded()) {
                return null;
            }
            return tabPlayer;
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
    }
}
