package com.github.vanes430.risinglava.combat;

import com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker;
import com.github.vanes430.risinglava.session.RisingLavaSession;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.UUID;

/**
 * Buff Haste berkala, reset vital pemain, persiapan pemain hidup, dan
 * masa kebal damage RisingLava.
 */
public final class PlayerBuffService {

    private final RisingLavaSession session;
    private final EventInvulnerabilityTracker invulnerabilityTracker = new EventInvulnerabilityTracker();
    private BukkitTask buffTask;

    public PlayerBuffService(final RisingLavaSession session) {
        this.session = session;
    }

    /** Perbarui buff Haste untuk semua pemain hidup secara berkala. */
    public void startBuffRenewal() {
        long renewTicks = Math.max(1L, session.settings().getHasteRenewTicks());
        buffTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), () -> {
            if (!session.isRunning()) {
                return;
            }
            for (Player player : session.registry().onlineAlivePlayers()) {
                applyHaste(player);
            }
        }, renewTicks, renewTicks);
    }

    public void stopBuffRenewal() {
        cancelTask(buffTask);
        buffTask = null;
    }

    /** Siapkan kondisi pemain hidup: survival, health/food penuh, Haste. */
    public void prepareAlivePlayer(final Player player) {
        player.setGameMode(GameMode.SURVIVAL);
        resetVitals(player);
        applyHaste(player);
    }

    /** Restore combat vitals without leaving death or potion effects behind. */
    public static void resetVitals(final Player player) {
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);
        player.setFoodLevel(20);
        player.setSaturation(20.0f);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
    }

    public void applyHaste(final Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE,
                session.settings().getHasteDurationTicks(),
                session.settings().getHasteAmplifier(),
                false, false, true), true);
    }

    public void markInvulnerable(final Player player) {
        invulnerabilityTracker.markInvulnerableSeconds(player.getUniqueId(),
                session.settings().getRespawnInvulnerabilitySeconds());
    }

    public boolean isInvulnerable(final Player player) {
        return invulnerabilityTracker.isInvulnerable(player.getUniqueId());
    }

    public void clear(final UUID uuid) {
        invulnerabilityTracker.clear(uuid);
    }

    public void clearAll() {
        invulnerabilityTracker.clearAll();
    }

    private static void cancelTask(final BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }
}
