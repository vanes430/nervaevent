package com.github.vanes430.eventcore.effects;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.config.MessageFile;

/** Shared sound, countdown, and kill-effect helpers for event plugins. */
public final class EventEffectsService {

    private static final float FINAL_PITCH = 1.4f;
    private static final float SOUND_VOLUME_MULTIPLIER = 3.0f;

    private final EventCorePlugin eventCorePlugin;

    public EventEffectsService(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
    }

    public void playSound(final Player player, final Sound sound,
                          final float volume, final float pitch) {
        if (player == null || sound == null) {
            return;
        }
        player.playSound(player.getLocation(), sound,
                volume > 0 ? volume * SOUND_VOLUME_MULTIPLIER : volume, pitch);
    }

    public void playSound(final Collection<? extends Player> players, final Sound sound,
                          final float volume, final float pitch) {
        if (players == null) {
            return;
        }
        for (Player player : players) {
            playSound(player, sound, volume, pitch);
        }
    }

    public void broadcastKillFeed(final Collection<? extends Player> audience,
                                  final String victimName,
                                  final Player killer,
                                  final String cause) {
        if (audience == null || audience.isEmpty() || victimName == null) {
            return;
        }

        MessageFile messages = eventCorePlugin.getMessageManager().getMessages(eventCorePlugin);
        Component message;
        if (killer != null) {
            message = messages.getMessage("killfeed.player",
                    Placeholder.unparsed("victim", victimName),
                    Placeholder.unparsed("killer", killer.getName()));
        } else {
            String normalizedCause = cause == null ? "" : cause.trim().toLowerCase(Locale.ROOT);
            String messageKey = switch (normalizedCause) {
                case "lava" -> "killfeed.lava";
                case "border" -> "killfeed.border";
                default -> "killfeed.other";
            };
            message = messages.getMessage(messageKey,
                    Placeholder.unparsed("victim", victimName));
        }

        for (Player player : audience) {
            if (player != null && player.isOnline()) {
                player.sendMessage(message);
            }
        }
    }

    /**
     * Schedule sounds for the final {@code min(totalSeconds, tickSeconds)} seconds.
     * Each remaining second gets its own task, delayed relative to the start of
     * the full countdown.
     */
    public List<BukkitTask> scheduleCountdownTicks(
            final JavaPlugin plugin,
            final Supplier<Collection<? extends Player>> playersSupplier,
            final int totalSeconds,
            final int tickSeconds,
            final Sound sound,
            final float volume,
            final BooleanSupplier activeGuard) {
        List<BukkitTask> tasks = new ArrayList<>();
        int tickCount = Math.min(totalSeconds, tickSeconds);
        if (tickCount <= 0) {
            return tasks;
        }

        for (int remainingSeconds = tickCount; remainingSeconds >= 1; remainingSeconds--) {
            final int currentRemaining = remainingSeconds;
            final float pitch = countdownPitch(currentRemaining, tickCount);
            long delayTicks = (long) (totalSeconds - currentRemaining) * 20L;
            BukkitTask task = plugin.getServer().getScheduler().runTaskLater(
                    plugin, () -> {
                        if (activeGuard != null && !activeGuard.getAsBoolean()) {
                            return;
                        }
                        Collection<? extends Player> players = playersSupplier == null
                                ? null : playersSupplier.get();
                        playSound(players, sound, volume, pitch);
                    }, delayTicks);
            tasks.add(task);
        }
        return tasks;
    }

    public void playKillEffects(final Location deathLocation, final Player killer,
                                final boolean lightning, final Sound killSound,
                                final float volume, final float pitch) {
        if (lightning && deathLocation != null && deathLocation.getWorld() != null) {
            deathLocation.getWorld().strikeLightningEffect(deathLocation);
        }
        if (killer != null && killer.isOnline() && killSound != null) {
            playSound(killer, killSound, volume, pitch);
        }
    }

    /** Pitch for a countdown with {@code tickCount} evenly spaced notes. */
    public static float countdownPitch(final int remainingSeconds, final int tickCount) {
        if (tickCount == 3) {
            if (remainingSeconds == 3) {
                return 1.1f;
            }
            if (remainingSeconds == 2) {
                return 1.25f;
            }
            return FINAL_PITCH;
        }
        if (tickCount <= 1) {
            return FINAL_PITCH;
        }

        float startPitch = tickCount > 3 ? 1.0f : 1.1f;
        float progress = (float) (tickCount - remainingSeconds) / (float) (tickCount - 1);
        return startPitch + (FINAL_PITCH - startPitch) * progress;
    }
}
