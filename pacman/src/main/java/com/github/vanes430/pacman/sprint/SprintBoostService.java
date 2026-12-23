package com.github.vanes430.pacman.sprint;

import com.github.vanes430.pacman.session.PacmanSession;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/**
 * Vanilla double-W sprint boost (no extra Speed potion): drains mass slowly
 * while sprinting above min-mass and drops a snowball pellet behind the player.
 */
public final class SprintBoostService {

    private final PacmanSession session;
    private BukkitTask task;

    public SprintBoostService(final PacmanSession session) {
        this.session = session;
    }

    public void start() {
        long interval = session.settings().getSprintPelletDropIntervalTicks();
        task = Bukkit.getScheduler().runTaskTimer(session.plugin(), () -> tick(interval), interval, interval);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick(final long intervalTicks) {
        if (!session.isRunning()) {
            return;
        }
        double minMass = session.settings().getMinMass();
        double drain = session.settings().getSprintDrainMassPerSecond() * (intervalTicks / 20.0);
        if (drain <= 0.0) {
            return;
        }
        for (Player player : session.onlineAlivePlayers()) {
            if (!player.isSprinting()) {
                continue;
            }
            double currentMass = session.sizeService().getMass(player.getUniqueId());
            if (currentMass <= minMass) {
                continue;
            }
            session.sizeService().setMass(player, Math.max(minMass, currentMass - drain));
            PacmanSession.Participant data = session.getParticipant(player.getUniqueId());
            if (data != null && data.points > 0) {
                data.points = Math.max(0, data.points - (int) Math.round(drain));
            }
            Vector back = player.getLocation().getDirection().setY(0.0);
            if (back.lengthSquared() > 0.001) {
                back.normalize().multiply(-1.0);
            }
            Location dropLoc = player.getLocation().clone().add(back);
            session.foodService().spawnPelletAt(dropLoc);
            if (dropLoc.getWorld() != null) {
                Location trailLoc = dropLoc.clone().add(0.0, 0.25, 0.0);
                dropLoc.getWorld().spawnParticle(Particle.CLOUD, trailLoc, 3, 0.15, 0.05, 0.15, 0.01);
                dropLoc.getWorld().spawnParticle(Particle.SNOWFLAKE, trailLoc, 2, 0.18, 0.08, 0.18, 0.01);
            }
            session.uiService().updatePlayer(player);
        }
    }
}
