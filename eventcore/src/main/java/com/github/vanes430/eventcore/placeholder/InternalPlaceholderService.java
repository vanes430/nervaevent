package com.github.vanes430.eventcore.placeholder;

import org.bukkit.entity.Player;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.registration.RegistrationManager;
import com.github.vanes430.eventcore.util.TimeService;

/**
 * EventCore's own standalone placeholders — resolved internally, no
 * PlaceholderAPI needed. PAPI-style tokens namespaced with the eventcore
 * plugin identity:
 * <ul>
 *   <li>{@code %eventcore_time_wib%} — current time from {@link TimeService}
 *       (zone/format/locale from eventcore config.yml)</li>
 *   <li>{@code %eventcore_player_name%} — the player's name</li>
 *   <li>{@code %eventcore_active_event%} — active/last minigame display name</li>
 *   <li>{@code %eventcore_registered_count%} — registered player count</li>
 * </ul>
 */
public final class InternalPlaceholderService {

    public static final String TIME_WIB_PLACEHOLDER = "%eventcore_time_wib%";
    public static final String PLAYER_NAME_PLACEHOLDER = "%eventcore_player_name%";
    public static final String ACTIVE_EVENT_PLACEHOLDER = "%eventcore_active_event%";
    public static final String REGISTERED_COUNT_PLACEHOLDER = "%eventcore_registered_count%";

    private final TimeService timeService;
    private RegistrationManager registrationManager;

    public InternalPlaceholderService(final TimeService timeService) {
        this.timeService = timeService;
    }

    public void setRegistrationManager(final RegistrationManager registrationManager) {
        this.registrationManager = registrationManager;
    }

    /**
     * Resolve EventCore's own placeholders in text.
     *
     * @param player player context for player placeholders; may be null
     *               (player placeholders are left untouched)
     */
    public String resolve(final Player player, final String text) {
        if (text == null) {
            return null;
        }
        String result = text
                .replace(TIME_WIB_PLACEHOLDER, timeService.getCurrentTime())
                .replace(ACTIVE_EVENT_PLACEHOLDER, resolveActiveEventName())
                .replace(REGISTERED_COUNT_PLACEHOLDER, String.valueOf(resolveRegisteredCount()));
        if (player != null) {
            result = result.replace(PLAYER_NAME_PLACEHOLDER, player.getName());
        }
        return result;
    }

    private String resolveActiveEventName() {
        if (registrationManager == null || registrationManager.getActiveMinigame() == null) {
            return "";
        }
        return registrationManager.getActiveMinigame().getDisplayName();
    }

    private int resolveRegisteredCount() {
        return registrationManager == null ? 0 : registrationManager.getRegisteredCount();
    }
}
