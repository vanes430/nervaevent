package com.github.vanes430.risinglava.phase;

import com.github.vanes430.eventcore.ui.BossBarColor;
import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.combat.RisingLavaParticipantRegistry;
import com.github.vanes430.risinglava.session.RisingLavaSession;
import com.github.vanes430.risinglava.RisingLavaPlugin;

/**
 * Pengendali fase RisingLava: timer Fase 1, transisi, penjadwal Fase 2
 * (lava/border bergantian), bossbar, dan sudden death.
 */
public final class RisingLavaPhaseController {

    private static final String PHASE1_BOSSBAR_KEY = "game.bossbar.phase1";

    private final RisingLavaSession session;
    private int phase1SecondsRemaining;
    private BukkitTask phase1Task;
    private BukkitTask transitionTask;
    private BukkitTask phase2StageTask;
    private BukkitTask suddenDeathEndTask;
    private final PhaseBossBarService bossBarService;
    private RisingLavaLavaRiser lavaRiser;
    private CompletableFuture<Void> lavaIdleFuture = CompletableFuture.completedFuture(null);
    private boolean phase2SuddenDeath;
    private int lavaStartY;
    private int phase2LavaStepsRemaining;
    private int phase2BorderStepsRemaining;
    private boolean phase2NextIsLava;
    private long phase2NextStageAtMillis;
    private long transitionEndsAtMillis;

    public RisingLavaPhaseController(final RisingLavaSession session) {
        this.session = session;
        this.bossBarService = new PhaseBossBarService(session);
    }

    /** Hitung lavaStartY sekali sebelum antrean lokasi di-poll. */
    public void initializeLavaStartY() {
        this.lavaStartY = resolveLavaStartY();
    }

    public void startPhase1Timer() {
        RisingLavaSettings settings = session.settings();
        phase1SecondsRemaining = settings.getPhase1Seconds();
        if (phase1SecondsRemaining <= 0) {
            startPhase1EndCheck();
            return;
        }
    showPhaseBossBar(PHASE1_BOSSBAR_KEY, settings.getBossBarPhase1Color(),
                phase1SecondsRemaining);
        handlePhase1Second(phase1SecondsRemaining);
        phase1Task = Bukkit.getScheduler().runTaskTimer(session.plugin(), () -> {
            if (session.getState() != RisingLavaSession.State.PHASE1) {
                return;
            }
            phase1SecondsRemaining--;
            if (phase1SecondsRemaining <= 0) {
                cancelTask(phase1Task);
                phase1Task = null;
                startPhase1EndCheck();
                return;
            }
            handlePhase1Second(phase1SecondsRemaining);
        }, 20L, 20L);
    }

    /**
     * Peringatan waktu tersisa Fase 1: 60 detik (chat + title) dan hitung
     * mundur 5..1 detik (chat + title) sebelum transisi ke Fase 2.
     */
    private void handlePhase1Second(final int secondsRemaining) {
        RisingLavaPlugin plugin = session.plugin();
        if (secondsRemaining == 60) {
            for (Player player : session.registry().onlineParticipants()) {
                plugin.getMessages().sendMessage(player, "game.phase1.minute-warning");
                EventCore.showTitle(plugin, player,
                        "game.phase1.minute-warning-title",
                        "game.phase1.minute-warning-subtitle");
            }
            session.audienceService().playSoundToParticipants(
                    session.settings().getSounds().phase1Warning());
            return;
        }
        if (secondsRemaining <= 5 && secondsRemaining > 0) {
            String seconds = String.valueOf(secondsRemaining);
            for (Player player : session.registry().onlineParticipants()) {
                plugin.getMessages().sendMessage(player,
                        "game.phase1.countdown-chat", "seconds", seconds);
                EventCore.showTitle(plugin, player,
                        "game.phase1.countdown-title",
                        "game.phase1.countdown-subtitle",
                        "seconds", seconds);
            }
            session.audienceService().playSoundToParticipants(
                    session.settings().getSounds().phase1Countdown(), 0.7f,
                    phase1CountdownPitch(secondsRemaining));
        }
    }

    private static float phase1CountdownPitch(final int secondsRemaining) {
        if (secondsRemaining == 5) {
            return 1.0f;
        }
        if (secondsRemaining == 4) {
            return 1.1f;
        }
        if (secondsRemaining == 3) {
            return 1.2f;
        }
        if (secondsRemaining == 2) {
            return 1.35f;
        }
        return 1.5f;
    }

    /**
     * Akhir Fase 1: baca posisi semua peserta online di main thread (akses
     * entity harus di main thread), eliminasi peserta yang berada di bawah Y
     * mulai lava, lalu mulai transisi ke Fase 2.
     */
    private void startPhase1EndCheck() {
        if (session.getState() != RisingLavaSession.State.PHASE1) {
            return;
        }
        List<UUID> belowLavaStart = new ArrayList<>();
        for (Player player : session.registry().onlineParticipants()) {
            if (player.getLocation().getY() < lavaStartY) {
                belowLavaStart.add(player.getUniqueId());
            }
        }
        for (UUID uuid : belowLavaStart) {
            RisingLavaParticipantRegistry.Participant participant =
                    session.registry().getParticipant(uuid);
            if (participant == null || participant.eliminated) {
                continue;
            }
            Player player = Bukkit.getPlayer(uuid);
            session.respawnService().eliminateWithCause(player, participant,
                    RisingLavaParticipantRegistry.EliminationCause.LAVA, true);
        }
        beginTransition();
    }

    private void beginTransition() {
        if (session.getState() != RisingLavaSession.State.PHASE1) {
            return;
        }
        session.setState(RisingLavaSession.State.TRANSITION);
        // Perbarui papan skor + header/footer TAB ke fase Transisi.
        session.scoreboardService().updateGameScoreboards();
        // Bar 1 (Fase 1) berakhir di sini; Bar 2 baru muncul saat Fase 2 dimulai.
    removePhaseBossBar();
        int seconds = session.settings().getTransitionSeconds();
        transitionEndsAtMillis = System.currentTimeMillis()
                + Math.max(0, seconds) * 1000L;
        for (Player player : session.registry().onlineAlivePlayers()) {
            EventCore.showTitle(session.plugin(), player,
                    "game.transition.title", "game.transition.subtitle",
                    "seconds", String.valueOf(seconds));
            EventCore.playSound(player, Sound.BLOCK_BELL_USE, 0.7f, 1.0f);
        }
        if (seconds <= 0) {
            beginPhase2();
            return;
        }
        transitionTask = Bukkit.getScheduler().runTaskLater(session.plugin(),
                this::beginPhase2, seconds * 20L);
    }

    private void beginPhase2() {
        if (session.getState() != RisingLavaSession.State.TRANSITION) {
            return;
        }
        session.setState(RisingLavaSession.State.PHASE2);
        session.scoreboardService().updateGameScoreboards();
        session.plugin().getMessages().broadcast("game.phase2.started-chat");
        for (Player player : session.registry().onlineAlivePlayers()) {
            EventCore.showTitle(session.plugin(), player,
                    "game.phase2.started-title", "game.phase2.started-subtitle");
        }
        session.audienceService().playSoundToParticipants(
                session.settings().getSounds().phase2Start());
        RisingLavaSettings settings = session.settings();
        int stageSeconds = Math.max(1, settings.getStageSeconds());
        int lavaSteps = stepsFor(settings.getLavaRiseSeconds(), stageSeconds);
        int borderSteps = stepsFor(settings.getBorderShrinkSeconds(), stageSeconds);
        int stageTicks = stageSeconds * 20;
        lavaRiser = new RisingLavaLavaRiser(session.plugin(), session.world(),
                session.arenaCenterX(), session.arenaCenterZ(),
                settings.getArenaRadius(), lavaStartY, settings.getLavaMaxY(),
                lavaSteps);
        phase2LavaStepsRemaining = lavaSteps;
        phase2BorderStepsRemaining = borderSteps;
        phase2NextIsLava = true;
        phase2SuddenDeath = false;
        phase2NextStageAtMillis = System.currentTimeMillis() + stageTicks * 50L;
        // Bar 2: indikator statis "Fase 2 sedang berjalan" selama seluruh Fase 2.
        bossBarService.startPhase2BossBars();
        session.effectsService().startPhase2Effects(lavaRiser,
                (lavaSteps + borderSteps) * stageTicks);
        startPhase2Countdowns(lavaSteps, borderSteps, stageSeconds, stageTicks);
    }

    /**
     * Penjadwal Fase 2: setiap {@code stageSeconds} bergantian antara hitung
     * mundur lava (Bar 3) dan hitung mundur border (Bar 4). Saat hitung mundur
     * selesai, langkah elemen dijalankan lalu bar-nya disembunyikan; bar
     * berikutnya langsung muncul untuk langkah selanjutnya.
     */
    private void startPhase2Countdowns(final int lavaSteps, final int borderSteps,
                                       final int stageSeconds, final int stageTicks) {
        final int[] lavaRemaining = {Math.max(0, lavaSteps)};
        final int[] borderRemaining = {Math.max(0, borderSteps)};
        final int[] borderStep = {0};
        Boolean first = nextPhase2Element(true, lavaRemaining[0], borderRemaining[0]);
        if (first == null) {
            return;
        }
        final boolean[] nextIsLava = {first};
        phase2NextIsLava = first;
        phase2NextStageAtMillis = System.currentTimeMillis() + stageTicks * 50L;
        showPhase2Countdown(nextIsLava[0], stageSeconds);
        phase2StageTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), () -> {
            if (session.getState() != RisingLavaSession.State.PHASE2) {
                return;
            }
            bossBarService.hidePhase2Countdown();
            if (nextIsLava[0]) {
                if (phase2SuddenDeath) {
                    if (lavaRiser != null && lavaRiser.stepLavaSuddenDeath()) {
                        eliminatePlayersBelowCurrentLava();
                        session.audienceService().playSoundToParticipants(
                                session.settings().getSounds().lavaRise());
                    } else {
                        phase2NextStageAtMillis = Long.MAX_VALUE;
                        cancelTask(phase2StageTask);
                        phase2StageTask = null;
                        session.endWithCurrentRanking();
                        return;
                    }
                } else if (lavaRemaining[0] > 0 && lavaRiser != null) {
                    if (lavaRiser.stepLava()) {
                        eliminatePlayersBelowCurrentLava();
                        lavaRemaining[0]--;
                        session.audienceService().playSoundToParticipants(
                                session.settings().getSounds().lavaRise());
                    } else if (lavaRiser.isComplete()) {
                        lavaRemaining[0] = 0;
                    }
                }
            } else if (borderRemaining[0] > 0) {
                borderStep[0]++;
                session.arenaService().stepBorderShrink(session.world(),
                        borderStep[0], borderSteps);
                borderRemaining[0]--;
                session.audienceService().playSoundToParticipants(
                        session.settings().getSounds().borderShrink());
            }
            phase2LavaStepsRemaining = lavaRemaining[0];
            phase2BorderStepsRemaining = borderRemaining[0];
            Boolean next;
            if (phase2SuddenDeath) {
                next = Boolean.TRUE;
            } else {
                next = nextPhase2Element(!nextIsLava[0],
                        lavaRemaining[0], borderRemaining[0]);
            }
            if (next == null) {
    cancelPhase2CountdownTasks();
                // Semua langkah lava dan border selesai: jadwalkan akhir game
                // setelah grace, lalu lanjutkan lava sudden death bila aktif.
                session.scheduleEndCheck();
                scheduleSuddenDeathEnd();
                if (session.settings().isLavaSuddenDeathEnabled()
                        && lavaRiser != null && lavaRiser.canStepSuddenDeath()) {
                    phase2SuddenDeath = true;
                    next = Boolean.TRUE;
                } else {
                    phase2NextStageAtMillis = Long.MAX_VALUE;
                    cancelTask(phase2StageTask);
                    phase2StageTask = null;
                    return;
                }
            }
            nextIsLava[0] = next;
            phase2NextIsLava = next;
            phase2NextStageAtMillis = System.currentTimeMillis() + stageTicks * 50L;
            showPhase2Countdown(nextIsLava[0], stageSeconds);
        }, stageTicks, stageTicks);
    }

    /**
     * Sudden death: lava tetap naik satu blok tiap stage sampai batas atas
     * dunia, dan game diakhiri setelah {@code lava.sudden-death.grace-seconds}
     * dengan peringkat pemain yang masih hidup.
     */
    private void scheduleSuddenDeathEnd() {
        if (suddenDeathEndTask != null) {
            return;
        }
        long graceSeconds = session.settings().getLavaSuddenDeathGraceSeconds();
        if (graceSeconds <= 0L) {
            Bukkit.getScheduler().runTask(session.plugin(), () -> {
                if (session.getState() == RisingLavaSession.State.PHASE2) {
                    session.endWithCurrentRanking();
                }
            });
            return;
        }
        suddenDeathEndTask = Bukkit.getScheduler().runTaskLater(session.plugin(), () -> {
            suddenDeathEndTask = null;
            if (session.getState() == RisingLavaSession.State.PHASE2) {
                session.endWithCurrentRanking();
            }
        }, graceSeconds * 20L);
    }

    /**
     * Pilih elemen Fase 2 berikutnya: utamakan elemen yang diminta agar
     * lava/border bergantian, tetapi lewati elemen yang langkahnya sudah habis.
     * {@code true} = lava, {@code false} = border, {@code null} = semua habis.
     */
    private static Boolean nextPhase2Element(final boolean preferLava,
                                             final int lavaRemaining,
                                             final int borderRemaining) {
        if (preferLava) {
            if (lavaRemaining > 0) {
                return Boolean.TRUE;
            }
            if (borderRemaining > 0) {
                return Boolean.FALSE;
            }
        } else {
            if (borderRemaining > 0) {
                return Boolean.FALSE;
            }
            if (lavaRemaining > 0) {
                return Boolean.TRUE;
            }
        }
        return null;
    }

    private void showPhase2Countdown(final boolean lava, final int stageSeconds) {
    cancelPhase2CountdownTasks();
        if (!bossBarService.hasPhase2BossBars()) {
            return;
        }
        if (lava) {
            if (lavaRiser != null) {
                int nextLavaY = lavaRiser.getNextLavaY();
                String y = String.valueOf(nextLavaY);
                RisingLavaPlugin plugin = session.plugin();
                for (Player player : session.registry().onlineAlivePlayers()) {
                    if (player.getLocation().getY() < nextLavaY) {
                        plugin.getMessages().sendMessage(player,
                                "game.phase2.climb-warning", "y", y);
                        EventCore.showTitle(plugin, player,
                                "game.phase2.climb-warning-title",
                                "game.phase2.climb-warning-subtitle", "y", y);
                        EventCore.playSound(player, Sound.BLOCK_BELL_USE, 0.8f, 1.2f);
                    }
                }
            }
            bossBarService.showLavaCountdown(stageSeconds);
            session.audienceService().playSoundToParticipants(
                    session.settings().getSounds().lavaCountdown());
        } else {
            bossBarService.showBorderCountdown(stageSeconds);
            session.audienceService().playSoundToParticipants(
                    session.settings().getSounds().borderCountdown());
        }
    schedulePhase2CountdownTicks(stageSeconds);
    }

    /** Eliminasi pemain yang masih di bawah level lava setelah langkah naik. */
    private void eliminatePlayersBelowCurrentLava() {
        if (lavaRiser == null) {
            return;
        }
        int currentLavaY = lavaRiser.getCurrentLavaY();
        List<Player> alivePlayers = new ArrayList<>(session.registry().onlineAlivePlayers());
        for (Player player : alivePlayers) {
            if (player.getLocation().getY() >= currentLavaY) {
                continue;
            }
            RisingLavaParticipantRegistry.Participant participant =
                    session.registry().getParticipant(player);
            if (participant == null || participant.eliminated || participant.respawnPending) {
                continue;
            }
            session.respawnService().eliminateWithCause(player, participant,
                    RisingLavaParticipantRegistry.EliminationCause.LAVA, true);
        }
    }

    public void schedulePhase2CountdownTicks(final int stageSeconds) {
        bossBarService.schedulePhase2CountdownTicks(stageSeconds);
    }

    public void cancelPhase2CountdownTasks() {
        bossBarService.cancelPhase2CountdownTasks();
    }

    /**
     * Number of steps ONE element (lava or border) gets during phase 2.
     * Steps alternate every {@code stageSeconds}, so one element's steps are
     * {@code 2 * stageSeconds} apart: steps = totalSeconds / (2 * stageSeconds).
     * e.g. 600 s / (2 × 10 s) = 30 steps per element → 60 ticks total = 600 s.
     */
    private static int stepsFor(final long totalSeconds, final int stageSeconds) {
        return (int) Math.max(1L, totalSeconds / (2L * Math.max(1, stageSeconds)));
    }

    private int resolveLavaStartY() {
        RisingLavaPlugin plugin = session.plugin();
        Integer lowestQueuedY = EventCore.getLowestQueuedLocationY(plugin.getQueueKey());
        int baseY = lowestQueuedY != null
                ? lowestQueuedY
                : session.world().getHighestBlockYAt(
                        session.arenaCenterX(), session.arenaCenterZ()) + 1;
        int startY = baseY - session.settings().getLavaStartOffsetBelowPool();
        return Math.max(session.world().getMinHeight(),
                Math.min(startY, session.settings().getLavaMaxY()));
    }

    public void addPlayerToBossBars(final Player player) {
        bossBarService.addPlayerToBossBars(player);
    }

    public void removePlayerFromBossBars(final Player player) {
        bossBarService.removePlayerFromBossBars(player);
    }

    /** Batalkan timer fase yang masih berjalan tanpa menyentuh state dunia. */
    public void cancelTimers() {
        cancelTask(phase1Task);
        phase1Task = null;
        cancelTask(transitionTask);
        transitionTask = null;
        cancelTask(phase2StageTask);
        phase2StageTask = null;
        cancelTask(suddenDeathEndTask);
        suddenDeathEndTask = null;
    cancelPhase2CountdownTasks();
        phase2SuddenDeath = false;
    }

    /** Hentikan lava riser dan seluruh bossbar fase. */
    public void stopWorld() {
    cancelPhase2CountdownTasks();
        if (lavaRiser != null) {
            RisingLavaLavaRiser riser = lavaRiser;
            lavaRiser = null;
            riser.stop();
            lavaIdleFuture = riser.whenIdle();
        }
        bossBarService.stopPhase2BossBars();
    removePhaseBossBar();
    }

    public CompletableFuture<Void> whenIdle() {
        return lavaIdleFuture;
    }

    public int getPhase1SecondsRemaining() {
        return phase1SecondsRemaining;
    }

    public long getTransitionEndsAtMillis() {
        return transitionEndsAtMillis;
    }

    public int getPhase2LavaStepsRemaining() {
        return phase2LavaStepsRemaining;
    }

    public int getPhase2BorderStepsRemaining() {
        return phase2BorderStepsRemaining;
    }

    public long getPhase2NextStageAtMillis() {
        return phase2NextStageAtMillis;
    }

    public boolean isPhase2NextIsLava() {
        return phase2NextIsLava;
    }

    public void showPhaseBossBar(final String messageKey, final BossBarColor color,
                          final int totalSeconds) {
        bossBarService.showPhaseBossBar(messageKey, color, totalSeconds);
    }

    public void removePhaseBossBar() {
        bossBarService.removePhaseBossBar();
    }

    private static void cancelTask(final BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }
}
