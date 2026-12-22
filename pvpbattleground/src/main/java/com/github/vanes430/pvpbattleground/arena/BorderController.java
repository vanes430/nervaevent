package com.github.vanes430.pvpbattleground.arena;

import com.github.vanes430.eventcore.ui.EventBossBar;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.ui.EventTabBossBar;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;

/**
 * Manages PvPBattleground's border shrink schedule, bossbar lifecycle, and
 * final-border announcement for a session.
 */
public final class BorderController {

    private final PvPBattlegroundSession session;
    private EventBossBar borderBossBar;
    private EventTabBossBar tabBorderBossBar;
    private BukkitTask borderFinalTask;
    private BukkitTask borderStepTask;
    private final List<BukkitTask> borderCountdownTasks = new ArrayList<>();

    public BorderController(final PvPBattlegroundSession session) {
        this.session = session;
    }

    /**
     * Start the border shrink schedule and bossbar countdown for this session.
     */
    public void start(final long shrinkSeconds, final int borderSteps) {
        PvPBattlegroundArenaService arenaService = session.arenaService();
        if (shrinkSeconds > 0L) {
            long totalTicks = shrinkSeconds * 20L;
            long stepTicks = Math.max(1L, totalTicks / borderSteps);
            int stepSeconds = (int) Math.max(1L, Math.round(stepTicks / 20.0));
            showBorderCountdown(stepSeconds);
            borderStepTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), new Runnable() {
                private int completedSteps;

                @Override
                public void run() {
                    if (!session.isRunning()) {
                        cancelStepTask();
                        return;
                    }
                    hideBossBar();
                    completedSteps++;
                    arenaService.stepBorderShrink(session.world(),
                            session.arenaCenterX(), session.arenaCenterZ(),
                            completedSteps, borderSteps);
                    session.audienceService().playSoundToParticipants(
                            session.settings().getSounds().borderShrink(), 0.6f, 0.85f);
                    if (completedSteps < borderSteps) {
                        showBorderCountdown(stepSeconds);
                    } else {
                        removeBossBar();
                        cancelStepTask();
                        cancelCountdownTasks();
                    }
                }
            }, stepTicks, stepTicks);
            borderFinalTask = Bukkit.getScheduler().runTaskLater(session.plugin(), () -> {
                cancelCountdownTasks();
                if (!session.isRunning()) {
                    removeBossBar();
                    return;
                }
                arenaService.applyFinalBorderSize(session.world(),
                        session.arenaCenterX(), session.arenaCenterZ());
                removeBossBar();
                broadcastBorderFinal();
            }, totalTicks);
        } else {
            arenaService.applyFinalBorderSize(session.world(),
                    session.arenaCenterX(), session.arenaCenterZ());
            broadcastBorderFinal();
        }
    }

    /** Stop every task and remove all border bossbars (session stop/cleanup). */
    public void stop() {
        cancelCountdownTasks();
        removeBossBar();
        cancelStepTask();
        if (borderFinalTask != null) {
            borderFinalTask.cancel();
            borderFinalTask = null;
        }
    }

    private void broadcastBorderFinal() {
        PvPBattlegroundSettings settings = session.settings();
        session.plugin().getMessages().broadcast("game.border.final",
                "size", formatSize(settings.getBorderFinalSize()));
        session.audienceService().playSoundToParticipants(settings.getSounds().borderFinal(),
                0.65f, 0.9f);
    }

    private void showBorderCountdown(final int stepSeconds) {
        cancelCountdownTasks();
        hideBossBar();
        PvPBattlegroundSettings settings = session.settings();
        if (settings.getTab().enabled() && settings.getTab().bossbarEnabled()) {
            tabBorderBossBar = EventCore.showTabCountdownBossBar(session.plugin(), "border",
                    "game.bossbar.border", settings.getBossBarBorderColor(),
                    session.registry().onlineParticipants(), stepSeconds);
        }
        if (tabBorderBossBar == null) {
            borderBossBar = EventCore.showCountdownBossBar(session.plugin(),
                    "game.bossbar.border", settings.getBossBarBorderColor(),
                    session.registry().onlineParticipants(), stepSeconds);
        }
        session.audienceService().playSoundToParticipants(
                settings.getSounds().borderCountdown(), 0.7f, 1.1f);
        scheduleCountdownTicks(stepSeconds);
    }

    private void scheduleCountdownTicks(final int stepSeconds) {
        if (stepSeconds <= 0) {
            return;
        }
        borderCountdownTasks.addAll(EventCore.scheduleCountdownTicks(
                session.plugin(), () -> session.registry().onlineParticipants(),
                stepSeconds, 3, Sound.BLOCK_NOTE_BLOCK_PLING, 0.45f, session::isRunning));
    }

    public void cancelCountdownTasks() {
        for (BukkitTask task : borderCountdownTasks) {
            if (task != null) {
                task.cancel();
            }
        }
        borderCountdownTasks.clear();
    }

    /** Sembunyikan countdown saat ini tanpa menghapus handle TAB dari cache. */
    public void hideBossBar() {
        if (tabBorderBossBar != null) {
            tabBorderBossBar.hide();
            tabBorderBossBar = null;
        }
        if (borderBossBar != null) {
            borderBossBar.remove();
            borderBossBar = null;
        }
    }

    public void removeBossBar() {
        if (tabBorderBossBar != null) {
            tabBorderBossBar.remove();
            tabBorderBossBar = null;
        }
        if (borderBossBar != null) {
            borderBossBar.remove();
            borderBossBar = null;
        }
    }

    private void cancelStepTask() {
        if (borderStepTask != null) {
            borderStepTask.cancel();
            borderStepTask = null;
        }
    }

    public void addPlayer(final Player player) {
        if (tabBorderBossBar != null) {
            tabBorderBossBar.addPlayer(player);
        } else if (borderBossBar != null && borderBossBar.isActive()) {
            borderBossBar.addPlayer(player);
        }
    }

    public void removePlayer(final Player player) {
        if (tabBorderBossBar != null) {
            tabBorderBossBar.removePlayer(player);
        } else if (borderBossBar != null) {
            borderBossBar.removePlayer(player);
        }
    }

    private static String formatSize(final double size) {
        return String.format(Locale.ROOT, "%.0f", size);
    }
}
