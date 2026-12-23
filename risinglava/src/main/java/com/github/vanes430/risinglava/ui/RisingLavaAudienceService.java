package com.github.vanes430.risinglava.ui;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.combat.RisingLavaParticipantRegistry;
import com.github.vanes430.risinglava.session.RisingLavaSession;

/**
 * Penyiaran ke pemain: efek suara, kill feed eliminasi, dan tampilan Juara
 * 1/2/3 di action bar setelah event selesai.
 */
public final class RisingLavaAudienceService {

    private final RisingLavaSession session;
    private BukkitTask winnerDisplayTask;

    public RisingLavaAudienceService(final RisingLavaSession session) {
        this.session = session;
    }

    /** Putar efek suara ke semua peserta yang sedang online. */
    public void playSoundToParticipants(final Sound sound) {
    playSoundToParticipants(sound, 1.0f, 1.0f);
    }

    public void playSoundToParticipants(final Sound sound, final float volume, final float pitch) {
        if (sound == null) {
            return;
        }
        EventCore.playSound(session.registry().onlineParticipants(), sound, volume, pitch);
    }

    /** Siarkan eliminasi ke seluruh server sesuai konfigurasi kill feed. */
    public void broadcastElimination(final RisingLavaParticipantRegistry.Participant participant,
                              final RisingLavaParticipantRegistry.EliminationCause cause,
                              final String killerName,
                              final boolean killFeedAlreadyBroadcast) {
        if (session.settings().getEffects().killfeed()) {
            if (killFeedAlreadyBroadcast
                    && (cause == RisingLavaParticipantRegistry.EliminationCause.PLAYER
                    || cause == RisingLavaParticipantRegistry.EliminationCause.LAVA
                    || cause == RisingLavaParticipantRegistry.EliminationCause.BORDER)) {
                // Kill feed was already sent when the death was recorded; keep going
                // so the permanent-elimination notice still reaches chat below.
            } else if (cause == RisingLavaParticipantRegistry.EliminationCause.PLAYER
                    && killerName != null) {
                Player killer = Bukkit.getPlayerExact(killerName);
                if (killer != null) {
                    EventCore.broadcastKillFeed(session.registry().onlineParticipants(),
                            participant.name, killer, "player");
                }
            } else if (cause == RisingLavaParticipantRegistry.EliminationCause.LAVA) {
                EventCore.broadcastKillFeed(session.registry().onlineParticipants(),
                        participant.name, null, "lava");
            } else if (cause == RisingLavaParticipantRegistry.EliminationCause.BORDER) {
                EventCore.broadcastKillFeed(session.registry().onlineParticipants(),
                        participant.name, null, "border");
            }
        }
        session.plugin().getMessages().broadcast(
                "game.eliminated.broadcast", "player", participant.name);
    }

    /**
     * Tampilkan Juara 1/2/3 di action bar (bawah layar) secara berkala selama
     * durasi winner-display.duration-seconds setelah event selesai.
     */
    public void startWinnerDisplay(final String winnerName, final String secondName,
                            final String thirdName) {
    stopWinnerDisplay();
        RisingLavaSettings.WinnerDisplay display = session.settings().getWinnerDisplay();
        if (!display.enabled()) {
            return;
        }
        long durationTicks = display.durationSeconds() * 20L;
        long intervalTicks = display.intervalTicks();
        if (durationTicks <= 0L || intervalTicks <= 0L) {
            return;
        }
        Map<String, String> placeholders = Map.of(
                "winner", winnerName,
                "second", secondName,
                "third", thirdName);
        long[] elapsedTicks = {0L};
        winnerDisplayTask = Bukkit.getScheduler().runTaskTimer(
                session.plugin(), new Runnable() {
                    @Override
                    public void run() {
                        if (elapsedTicks[0] >= durationTicks
                                || !session.plugin().isEnabled()) {
    stopWinnerDisplay();
                            return;
                        }
                        for (Player player : session.registry().onlineParticipants()) {
                            session.plugin().getMessages().sendActionBar(
                                    player, "game.winner.actionbar", placeholders);
                        }
                        elapsedTicks[0] += intervalTicks;
                        if (elapsedTicks[0] >= durationTicks) {
    stopWinnerDisplay();
                        }
                    }
                }, 0L, intervalTicks);
    }

    public void stopWinnerDisplay() {
        if (winnerDisplayTask != null) {
            winnerDisplayTask.cancel();
            winnerDisplayTask = null;
        }
    }
}
