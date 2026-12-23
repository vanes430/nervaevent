package com.github.vanes430.pacman.combat;

import com.github.vanes430.pacman.session.PacmanSession;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Periodically applies global glowing to the Top 5 largest alive players.
 */
public final class TopFiveGlowService {

    private final PacmanSession session;
    private BukkitTask task;

    public TopFiveGlowService(final PacmanSession session) {
        this.session = session;
    }

    public void start() {
        long interval = session.settings().getGlowIntervalTicks();
        task = Bukkit.getScheduler().runTaskTimer(session.plugin(), this::refresh, interval, interval);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        clearAll();
    }

    public void refresh() {
        if (!session.isRunning()) {
            return;
        }
        int topCount = session.settings().getGlowTopCount();
        List<Player> alive = session.onlineAlivePlayers();
        alive.sort(Comparator.comparingDouble(
                (Player p) -> session.sizeService().getSize(p.getUniqueId())).reversed());

        Set<UUID> glowing = new HashSet<>();
        for (int i = 0; i < Math.min(topCount, alive.size()); i++) {
            glowing.add(alive.get(i).getUniqueId());
        }
        for (Player player : session.onlineParticipants()) {
            player.setGlowing(glowing.contains(player.getUniqueId()));
        }
    }

    public void clearPlayer(final Player player) {
        if (player != null && player.isOnline()) {
            player.setGlowing(false);
        }
    }

    public void clearAll() {
        for (Player player : session.onlineParticipants()) {
            player.setGlowing(false);
        }
    }
}
