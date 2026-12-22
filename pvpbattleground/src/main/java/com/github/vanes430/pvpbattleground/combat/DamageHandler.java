package com.github.vanes430.pvpbattleground.combat;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.ui.PvPBattlegroundAudienceService;

/**
 * Damage handling for PvPBattleground: alive-state preparation, friendly-fire
 * filtering, border damage, and death-cause tracking.
 */
public final class DamageHandler {

    private final PvPBattlegroundSession session;
    private final PvPBattlegroundCombatService combatService;
    private final Map<UUID, PvPBattlegroundAudienceService.DeathCause> lastDamageCauses =
            new ConcurrentHashMap<>();
    private final Set<UUID> applyingConfiguredDamage = ConcurrentHashMap.newKeySet();

    public DamageHandler(final PvPBattlegroundSession session,
                         final PvPBattlegroundCombatService combatService) {
        this.session = session;
        this.combatService = combatService;
    }

    /** Reset per-match damage tracking state. */
    public void reset() {
        lastDamageCauses.clear();
        applyingConfiguredDamage.clear();
    }

    /** Remove tracked damage-cause state for a player. */
    public void clearPlayer(final UUID uuid) {
        lastDamageCauses.remove(uuid);
    }

    /** Return and remove the last recorded damage cause for a player. */
    public PvPBattlegroundAudienceService.DeathCause removeLastDamageCause(final UUID uuid) {
        return lastDamageCauses.remove(uuid);
    }

    /** Record a damage cause for a player. */
    public void recordLastDamageCause(final UUID uuid,
                                      final PvPBattlegroundAudienceService.DeathCause cause) {
        lastDamageCauses.put(uuid, cause);
    }

    /** Kondisi hidup standar: survival, health/food penuh, starter kit. */
    public void prepareAlivePlayer(final Player player) {
        player.setGameMode(GameMode.SURVIVAL);
        player.setHealth(20.0);
        player.setFoodLevel(20);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        session.plugin().giveStarterKit(player);
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        PvPBattlegroundParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null) {
            return;
        }
        if (!session.world().equals(player.getWorld())) {
            return;
        }
        if (participant.eliminated || participant.dead) {
            event.setCancelled(true);
            return;
        }
        if (applyingConfiguredDamage.contains(player.getUniqueId())) {
            return;
        }
        if (combatService.isInvulnerable(player)) {
            event.setCancelled(true);
            return;
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == EntityDamageEvent.DamageCause.WORLD_BORDER) {
            event.setCancelled(true);
            return;
        }
        lastDamageCauses.put(player.getUniqueId(), mapDamageCause(cause));
    }

    /** Batalkan friendly fire (pemain atau proyektil dari rekan satu tim). */
    public void handleFriendlyFire(final EntityDamageByEntityEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        PvPBattlegroundParticipantRegistry.Participant victimParticipant =
                session.registry().getParticipant(victim);
        if (victimParticipant == null || victimParticipant.eliminated) {
            return;
        }
        if (!session.world().equals(victim.getWorld())) {
            return;
        }
        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        if (session.plugin().getTeamService().sameTeam(
                attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /** Damage border berkala + peringatan action bar di luar border. */
    public void applyBorderDamage() {
        if (!session.isRunning()) {
            return;
        }
        double damage = session.settings().getBorderDamage();
        if (damage <= 0.0) {
            return;
        }
        World world = session.world();
        for (Player player : session.registry().onlineAlivePlayers()) {
            if (!world.equals(player.getWorld()) || player.isDead()
                    || combatService.isInvulnerable(player)) {
                continue;
            }
            if (world.getWorldBorder().isInside(player.getLocation())) {
                continue;
            }
            session.plugin().getMessages().sendActionBar(player, "game.border.outside");
            lastDamageCauses.put(player.getUniqueId(),
                    PvPBattlegroundAudienceService.DeathCause.BORDER);
            applyingConfiguredDamage.add(player.getUniqueId());
            try {
                player.damage(damage);
            } finally {
                applyingConfiguredDamage.remove(player.getUniqueId());
            }
        }
    }

    /** Resolve the attacking player from a direct hit or projectile. */
    public static Player resolveAttacker(final Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile
                && projectile.getShooter() instanceof Player player) {
            return player;
        }
        return null;
    }

    /** Map a Bukkit damage cause to the audience killfeed cause. */
    public static PvPBattlegroundAudienceService.DeathCause mapDamageCause(
            final EntityDamageEvent.DamageCause cause) {
        if (cause == EntityDamageEvent.DamageCause.WORLD_BORDER) {
            return PvPBattlegroundAudienceService.DeathCause.BORDER;
        }
        return PvPBattlegroundAudienceService.DeathCause.OTHER;
    }

    /** Resolve a player's death cause from their last damage event. */
    public static PvPBattlegroundAudienceService.DeathCause resolveDeathCause(
            final Player player) {
        EntityDamageEvent lastDamage = player.getLastDamageCause();
        if (lastDamage == null) {
            return PvPBattlegroundAudienceService.DeathCause.OTHER;
        }
        return mapDamageCause(lastDamage.getCause());
    }

    /** Resolve the death cause from tracked damage or the player's last damage event. */
    public PvPBattlegroundAudienceService.DeathCause resolveDeathCause(final Player player,
                                                                        final UUID uuid) {
        PvPBattlegroundAudienceService.DeathCause cause = lastDamageCauses.remove(uuid);
        if (cause == null) {
            cause = resolveDeathCause(player);
        }
        return cause;
    }
}
