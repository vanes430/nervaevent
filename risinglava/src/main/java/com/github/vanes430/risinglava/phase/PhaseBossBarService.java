package com.github.vanes430.risinglava.phase;

import com.github.vanes430.eventcore.ui.BossBarColor;
import com.github.vanes430.eventcore.ui.EventBossBar;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.ui.EventTabBossBar;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import com.github.vanes430.risinglava.session.RisingLavaSession;

/**
 * Pengelola bossbar fase RisingLava: Bar 1 (hitung mundur Fase 1), Bar 2
 * (indikator statis Fase 2), Bar 3/4 (hitung mundur lava/border), serta
 * penjadwal task hitung mundur Fase 2.
 */
public final class PhaseBossBarService {

    private final RisingLavaSession session;
    private final List<BukkitTask> phase2CountdownTasks = new ArrayList<>();
    private RisingLavaPhase2BossBars phase2BossBars;
    private EventBossBar phaseBossBar;
    private EventTabBossBar tabPhaseBossBar;

    public PhaseBossBarService(final RisingLavaSession session) {
        this.session = session;
    }

    public void showPhaseBossBar(final String messageKey, final BossBarColor color,
                          final int totalSeconds) {
    removePhaseBossBar();
        if (session.settings().getTab().enabled()
                && session.settings().getTab().bossbarEnabled()) {
            tabPhaseBossBar = EventCore.showTabCountdownBossBar(session.plugin(), "phase1",
                    messageKey, color, session.registry().onlineParticipants(), totalSeconds);
        }
        if (tabPhaseBossBar == null) {
            phaseBossBar = EventCore.showCountdownBossBar(session.plugin(), messageKey, color,
                    session.registry().onlineParticipants(), totalSeconds);
        }
    }

    public void removePhaseBossBar() {
        if (tabPhaseBossBar != null) {
            tabPhaseBossBar.hide();
            tabPhaseBossBar = null;
        }
        if (phaseBossBar != null) {
            phaseBossBar.remove();
            phaseBossBar = null;
        }
    }

    public void startPhase2BossBars() {
        phase2BossBars = new RisingLavaPhase2BossBars(session,
                session.settings().getBossBarPhase2Color(),
                session.registry().onlineParticipants());
    }

    public boolean hasPhase2BossBars() {
        return phase2BossBars != null;
    }

    public void hidePhase2Countdown() {
        if (phase2BossBars != null) {
            phase2BossBars.hideCountdown();
        }
    }

    public void showLavaCountdown(final int stageSeconds) {
        if (phase2BossBars != null) {
            phase2BossBars.showLavaCountdown(
                    session.registry().onlineParticipants(), stageSeconds);
        }
    }

    public void showBorderCountdown(final int stageSeconds) {
        if (phase2BossBars != null) {
            phase2BossBars.showBorderCountdown(
                    session.registry().onlineParticipants(), stageSeconds);
        }
    }

    public void stopPhase2BossBars() {
        if (phase2BossBars != null) {
            phase2BossBars.stop();
            phase2BossBars = null;
        }
    }

    public void addPlayerToBossBars(final Player player) {
        if (tabPhaseBossBar != null) {
            tabPhaseBossBar.addPlayer(player);
        }
        if (phaseBossBar != null) {
            phaseBossBar.addPlayer(player);
        }
        if (phase2BossBars != null) {
            phase2BossBars.addPlayer(player);
        }
    }

    public void removePlayerFromBossBars(final Player player) {
        if (tabPhaseBossBar != null) {
            tabPhaseBossBar.removePlayer(player);
        }
        if (phaseBossBar != null) {
            phaseBossBar.removePlayer(player);
        }
        if (phase2BossBars != null) {
            phase2BossBars.removePlayer(player);
        }
    }

    public void schedulePhase2CountdownTicks(final int stageSeconds) {
        if (stageSeconds <= 0) {
            return;
        }
        phase2CountdownTasks.addAll(EventCore.scheduleCountdownTicks(
                session.plugin(), session.registry()::onlineParticipants,
                stageSeconds, 3, Sound.BLOCK_NOTE_BLOCK_PLING, 0.45f,
                () -> session.getState() == RisingLavaSession.State.PHASE2));
    }

    public void cancelPhase2CountdownTasks() {
        for (BukkitTask task : phase2CountdownTasks) {
            if (task != null) {
                task.cancel();
            }
        }
        phase2CountdownTasks.clear();
    }
}
