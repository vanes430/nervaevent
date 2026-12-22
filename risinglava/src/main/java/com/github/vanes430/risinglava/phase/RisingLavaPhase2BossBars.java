package com.github.vanes430.risinglava.phase;

import com.github.vanes430.eventcore.ui.BossBarColor;
import com.github.vanes430.eventcore.ui.EventBossBar;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.ui.EventTabBossBar;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collection;
import com.github.vanes430.risinglava.session.RisingLavaSession;

/**
 * Boss bar Fase 2:
 * <ul>
 *   <li>Bar 2 (statis): indikator bahwa Fase 2 sedang berjalan — tanpa hitung
 *       mundur, progress penuh dan tidak bergerak, tampil selama seluruh Fase 2
 *       sampai {@link #stop()}.</li>
 *   <li>Bar 3 (hitung mundur lava): {@code game.bossbar.phase2-lava} (RED),
 *       ditampilkan SEBELUM langkah lava naik.</li>
 *   <li>Bar 4 (hitung mundur border): {@code game.bossbar.phase2-border}
 *       (YELLOW), ditampilkan SEBELUM langkah border menyusut.</li>
 * </ul>
 * Memakai TAB-API bila fitur bossbar TAB aktif; bila tidak tersedia, fallback
 * ke bossbar Bukkit (EventCore). Hanya satu bar hitung mundur yang tampil pada
 * satu waktu; sesi memanggil {@link #showLavaCountdown} /
 * {@link #showBorderCountdown} untuk memulai hitung mundur dan
 * {@link #hideCountdown()} setelah langkah dijalankan.
 */
public final class RisingLavaPhase2BossBars {

    private static final String RUNNING_KEY = "game.bossbar.phase2-running";
    private static final String LAVA_KEY = "game.bossbar.phase2-lava";
    private static final String BORDER_KEY = "game.bossbar.phase2-border";

    private final JavaPlugin plugin;
    private final RisingLavaSession session;
    private final BossBar runningBossBar;
    private EventTabBossBar tabRunningBossBar;
    private EventBossBar countdownBossBar;
    private EventTabBossBar tabCountdownBossBar;
    private boolean stopped;

    public RisingLavaPhase2BossBars(final RisingLavaSession session,
                                    final BossBarColor runningColor,
                                    final Collection<? extends Player> players) {
        this.plugin = session.plugin();
        this.session = session;
        EventTabBossBar tabRunning = null;
        if (session.settings().getTab().enabled()
                && session.settings().getTab().bossbarEnabled()) {
            tabRunning = EventCore.showTabStaticBossBar(plugin, "phase2-running",
                    RUNNING_KEY, runningColor, players);
        }
        if (tabRunning != null) {
            this.tabRunningBossBar = tabRunning;
            this.runningBossBar = null;
            return;
        }
        this.tabRunningBossBar = null;
        LegacyComponentSerializer legacySerializer = LegacyComponentSerializer.builder()
                .character(LegacyComponentSerializer.SECTION_CHAR)
                .hexColors()
                .build();
        String runningTitle = legacySerializer.serialize(
                EventCore.getMessages(plugin).getMessage(RUNNING_KEY));
        // Bar 2: statis, progress penuh, tidak pernah bergerak sendiri.
        this.runningBossBar = Bukkit.createBossBar(runningTitle,
                BarColor.valueOf(runningColor.name()), BarStyle.SOLID);
        this.runningBossBar.setProgress(1.0);
        if (players != null) {
            for (Player player : players) {
                if (player != null) {
                    runningBossBar.addPlayer(player);
                }
            }
        }
    }

    /** Tampilkan Bar 3: hitung mundur sebelum lava naik. */
    public void showLavaCountdown(final Collection<? extends Player> players,
                                  final int totalSeconds) {
        showCountdown(LAVA_KEY, BossBarColor.RED, players, totalSeconds);
    }

    /** Tampilkan Bar 4: hitung mundur sebelum border menyusut. */
    public void showBorderCountdown(final Collection<? extends Player> players,
                                    final int totalSeconds) {
        showCountdown(BORDER_KEY, BossBarColor.YELLOW, players, totalSeconds);
    }

    /** Sembunyikan bar hitung mundur aktif (setelah langkahnya dijalankan). */
    public void hideCountdown() {
        if (tabCountdownBossBar != null) {
            tabCountdownBossBar.hide();
            tabCountdownBossBar = null;
        }
        if (countdownBossBar != null) {
            countdownBossBar.remove();
            countdownBossBar = null;
        }
    }

    /** Tambahkan pemain ke semua bar Fase 2 yang sedang tampil. */
    public void addPlayer(final Player player) {
        if (stopped || player == null) {
            return;
        }
        if (tabRunningBossBar != null) {
            tabRunningBossBar.addPlayer(player);
        } else if (runningBossBar != null) {
            runningBossBar.addPlayer(player);
        }
        if (tabCountdownBossBar != null) {
            tabCountdownBossBar.addPlayer(player);
        } else if (countdownBossBar != null) {
            countdownBossBar.addPlayer(player);
        }
    }

    /** Hapus pemain dari semua bar Fase 2 (mis. saat pemain keluar). */
    public void removePlayer(final Player player) {
        if (player == null) {
            return;
        }
        if (tabRunningBossBar != null) {
            tabRunningBossBar.removePlayer(player);
        } else if (runningBossBar != null) {
            runningBossBar.removePlayer(player);
        }
        if (tabCountdownBossBar != null) {
            tabCountdownBossBar.removePlayer(player);
        } else if (countdownBossBar != null) {
            countdownBossBar.removePlayer(player);
        }
    }

    /** Sembunyikan semua bar Fase 2 dan hentikan hitung mundur aktif. */
    public void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        hideCountdown();
        if (tabRunningBossBar != null) {
            tabRunningBossBar.hide();
            tabRunningBossBar = null;
        }
        if (runningBossBar != null) {
            runningBossBar.setVisible(false);
            runningBossBar.removeAll();
        }
    }

    private void showCountdown(final String messageKey, final BossBarColor color,
                               final Collection<? extends Player> players,
                               final int totalSeconds) {
        if (stopped) {
            return;
        }
        hideCountdown();
        if (session.settings().getTab().enabled()
                && session.settings().getTab().bossbarEnabled()) {
            tabCountdownBossBar = EventCore.showTabCountdownBossBar(plugin,
                    "phase2-countdown", messageKey, color, players, totalSeconds);
        }
        if (tabCountdownBossBar == null) {
            countdownBossBar = EventCore.showCountdownBossBar(plugin, messageKey, color,
                    players, totalSeconds);
        }
    }
}
