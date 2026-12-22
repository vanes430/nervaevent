package com.github.vanes430.eventcore.combat;

import org.bukkit.EntityEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.effects.EventEffectsService;

/** Shared cancelled-death cleanup and spectator revive countdown helpers. */
public final class EventDeathReviveService {

    /** Default spectator-revive countdown duration in seconds. */
    public static final int DEFAULT_REVIVE_COUNTDOWN_SECONDS = 3;

    private final EventEffectsService eventEffectsService;

    public EventDeathReviveService(final EventEffectsService eventEffectsService) {
        this.eventEffectsService = eventEffectsService;
    }

    public void resetPlayerOnCancelledDeath(final Player player, final Location deathLocation) {
        Location dropLocation = deathLocation != null && deathLocation.getWorld() != null
                ? deathLocation : null;
        if (dropLocation != null) {
            for (ItemStack item : player.getInventory().getContents()) {
                if (item != null && !item.getType().isAir()) {
                    dropLocation.getWorld().dropItemNaturally(dropLocation, item);
                }
            }
            ItemStack cursorItem = player.getItemOnCursor();
            if (cursorItem != null && !cursorItem.getType().isAir()) {
                dropLocation.getWorld().dropItemNaturally(dropLocation, cursorItem.clone());
            }
        }

        player.getInventory().clear();
        player.setItemOnCursor(null);
        player.setLevel(0);
        player.setExp(0f);
        player.setTotalExperience(0);

        for (PotionEffect activeEffect : player.getActivePotionEffects()) {
            player.removePotionEffect(activeEffect.getType());
        }
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            player.setHealth(maxHealth.getValue());
        }
        player.setFoodLevel(20);
        player.setSaturation(20f);
        player.setFireTicks(0);
        player.setFallDistance(0f);
    }

    public BukkitTask startSpectatorReviveCountdown(
            final JavaPlugin plugin,
            final Player player,
            final int seconds,
            final String titleKey,
            final String subtitleKey,
            final BooleanSupplier activeGuard,
            final Runnable onComplete) {
        player.setGameMode(GameMode.SPECTATOR);
        if (seconds <= 0) {
            return plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (isActive(activeGuard) && player.isOnline() && onComplete != null) {
                    onComplete.run();
                }
            });
        }

        final int[] remainingSeconds = {seconds};
        final BukkitTask[] countdownTask = new BukkitTask[1];
        countdownTask[0] = plugin.getServer().getScheduler().runTaskTimer(
                plugin, () -> {
                    if (!isActive(activeGuard) || !player.isOnline()) {
                        if (countdownTask[0] != null) {
                            countdownTask[0].cancel();
                        }
                        return;
                    }
                    if (remainingSeconds[0] > 0) {
                        int currentRemaining = remainingSeconds[0];
                        EventCore.showTitle(plugin, player, titleKey, subtitleKey,
                                "seconds", String.valueOf(currentRemaining));
                        EventCore.playSound(
                                player, Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f,
                                reviveCountdownPitch(currentRemaining, seconds));
                        remainingSeconds[0]--;
                        return;
                    }

                    if (countdownTask[0] != null) {
                        countdownTask[0].cancel();
                    }
                    if (isActive(activeGuard) && player.isOnline() && onComplete != null) {
                        onComplete.run();
                    }
                }, 0L, 20L);
        return countdownTask[0];
    }

    /** Run a spectator countdown followed by an asynchronous revive teleport. */
    public static BukkitTask executeSpectatorRevive(
            final JavaPlugin plugin,
            final Player player,
            final int countdownSeconds,
            final String countdownTitleKey,
            final String countdownSubtitleKey,
            final String revivedTitleKey,
            final String revivedSubtitleKey,
            final Sound revivedSound,
            final Supplier<Location> targetLocationSupplier,
            final BooleanSupplier activeGuard,
            final Runnable onRevived,
            final Runnable onFailed) {
        return EventCore.startSpectatorReviveCountdown(
                plugin, player, countdownSeconds, countdownTitleKey, countdownSubtitleKey,
                activeGuard, () -> {
                    if (!isActive(activeGuard) || !player.isOnline()) {
                        return;
                    }
                    Location target = targetLocationSupplier != null
                            ? targetLocationSupplier.get() : null;
                    if (target == null) {
                        if (onFailed != null) {
                            onFailed.run();
                        }
                        return;
                    }
                    player.teleportAsync(target).whenComplete((success, throwable) ->
                            plugin.getServer().getScheduler().runTask(plugin, () -> {
                                if (throwable != null || !Boolean.TRUE.equals(success)
                                        || !isActive(activeGuard) || !player.isOnline()) {
                                    if (onFailed != null) {
                                        onFailed.run();
                                    }
                                    return;
                                }
                                player.setGameMode(GameMode.SURVIVAL);
                                player.playEffect(EntityEffect.PROTECTED_FROM_DEATH);
                                player.setFireTicks(0);
                                player.setFallDistance(0f);
                                EventCore.showTitle(
                                        plugin, player, revivedTitleKey, revivedSubtitleKey);
                                EventCore.playSound(player, revivedSound, 0.5f, 1.1f);
                                if (onRevived != null) {
                                    onRevived.run();
                                }
                            }));
                });
    }

    private static float reviveCountdownPitch(final int remainingSeconds, final int seconds) {
        if (seconds > 3) {
            if (remainingSeconds > 3) {
                return 1.0f;
            }
            return EventEffectsService.countdownPitch(remainingSeconds, 3);
        }
        return EventEffectsService.countdownPitch(remainingSeconds, seconds);
    }

    private static boolean isActive(final BooleanSupplier activeGuard) {
        return activeGuard == null || activeGuard.getAsBoolean();
    }
}
