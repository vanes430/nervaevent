package com.github.vanes430.eventcore.ui;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.config.MessageManager;

/** Boss bar helper (Bukkit BossBar — global or targeted, permanent or countdown). */
public final class BossBarManager {

    private final EventCorePlugin eventCorePlugin;
    private final MessageManager messageManager;
    private final List<ActiveBossBar> activeBossBars = new CopyOnWriteArrayList<>();
    private final List<EventBossBar> activeEventBossBars = new CopyOnWriteArrayList<>();
    private final LegacyComponentSerializer legacySerializer = LegacyComponentSerializer.builder()
            .character(LegacyComponentSerializer.SECTION_CHAR)
            .hexColors()
            .build();

    public BossBarManager(final EventCorePlugin eventCorePlugin,
                          final MessageManager messageManager) {
        this.eventCorePlugin = eventCorePlugin;
        this.messageManager = messageManager;
    }

    /**
     * Show a boss bar to every online player.
     * <p>
     * {@code seconds == -1}: permanent — progress stays full and the bar never
     * disappears on its own. {@code seconds >= 1}: progress decreases every
     * tick for that many seconds, then the bar empties and is hidden/removed.
     * <p>
     * The title is read from {@code plugin}'s {@code messages.yml} by key and
     * rendered through MiniMessage (legacy-serialized for the Bukkit bar).
     */
    public void showBossBar(final JavaPlugin plugin, final String messageKey,
                            final BossBarColor color, final int seconds) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin must not be null");
        }
        if (messageKey == null || messageKey.isBlank()) {
            throw new IllegalArgumentException("messageKey must not be blank");
        }
        if (color == null) {
            throw new IllegalArgumentException("color must not be null");
        }
        if (seconds != -1 && seconds < 1) {
            throw new IllegalArgumentException("seconds must be -1 or >= 1");
        }

        Component titleComponent = messageManager.getMessages(plugin).getMessage(messageKey);
        String legacyTitle = legacySerializer.serialize(titleComponent);

        BossBar bossBar = Bukkit.createBossBar(legacyTitle, color.getBukkitColor(), BarStyle.SOLID);
        bossBar.setProgress(1.0);
        for (Player player : Bukkit.getOnlinePlayers()) {
            bossBar.addPlayer(player);
        }

        ActiveBossBar activeBossBar = new ActiveBossBar(bossBar);
        activeBossBars.add(activeBossBar);

        if (seconds > 0) {
            long totalTicks = seconds * 20L;
            long[] elapsedTicks = {0L};
            ScheduledTask scheduledTask = eventCorePlugin.getServer().getGlobalRegionScheduler()
                    .runAtFixedRate(eventCorePlugin, task -> {
                        elapsedTicks[0]++;
                        double progress = 1.0 - ((double) elapsedTicks[0] / (double) totalTicks);
                        if (progress <= 0.0) {
                            hideAndRemoveBossBar(activeBossBar);
                        } else {
                            bossBar.setProgress(progress);
                        }
                    }, 1L, 1L);
            activeBossBar.setScheduledTask(scheduledTask);
        }
    }

    /**
     * Show a boss bar with a countdown progress bar to a chosen set of players
     * (for example only the registered event participants).
     * <p>
     * The title is read from {@code plugin}'s {@code messages.yml} by key; the
     * {@code <time>} placeholder is replaced with the remaining time
     * ({@code m:ss}) and refreshed every second. The progress bar shrinks from
     * full to empty over {@code totalSeconds}. When the countdown reaches zero
     * the bar stays visible at 0 progress ({@code 0:00}) until
     * {@link EventBossBar#remove()} is called (or
     * {@link #removeBossBars()}).
     */
    public EventBossBar showCountdownBossBar(final JavaPlugin plugin, final String messageKey,
                                             final BossBarColor color,
                                             final Collection<? extends Player> players,
                                             final int totalSeconds) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin must not be null");
        }
        if (messageKey == null || messageKey.isBlank()) {
            throw new IllegalArgumentException("messageKey must not be blank");
        }
        if (color == null) {
            throw new IllegalArgumentException("color must not be null");
        }
        if (totalSeconds < 1) {
            throw new IllegalArgumentException("totalSeconds must be >= 1");
        }

        MessageFile messageFile = messageManager.getMessages(plugin);
        BossBar bossBar = Bukkit.createBossBar(
                renderCountdownTitle(messageFile, messageKey, totalSeconds),
                color.getBukkitColor(), BarStyle.SOLID);
        bossBar.setProgress(1.0);
        if (players != null) {
            for (Player player : players) {
                if (player != null) {
                    bossBar.addPlayer(player);
                }
            }
        }

        EventBossBar eventBossBar = new EventBossBar(bossBar);
        activeEventBossBars.add(eventBossBar);
        eventBossBar.setRemovalCallback(() -> activeEventBossBars.remove(eventBossBar));

        long totalTicks = totalSeconds * 20L;
        long[] elapsedTicks = {0L};
        long[] lastRenderedSeconds = {totalSeconds};
        ScheduledTask scheduledTask = eventCorePlugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(eventCorePlugin, task -> {
                    if (!eventBossBar.isActive()) {
                        task.cancel();
                        return;
                    }
                    elapsedTicks[0]++;
                    long remainingTicks = totalTicks - elapsedTicks[0];
                    if (remainingTicks <= 0L) {
                        bossBar.setProgress(0.0);
                        if (lastRenderedSeconds[0] != 0L) {
                            bossBar.setTitle(renderCountdownTitle(messageFile, messageKey, 0L));
                            lastRenderedSeconds[0] = 0L;
                        }
                        task.cancel();
                        return;
                    }
                    bossBar.setProgress((double) remainingTicks / (double) totalTicks);
                    long remainingSeconds = (remainingTicks + 19L) / 20L;
                    if (remainingSeconds != lastRenderedSeconds[0]) {
                        bossBar.setTitle(renderCountdownTitle(messageFile, messageKey, remainingSeconds));
                        lastRenderedSeconds[0] = remainingSeconds;
                    }
                }, 1L, 1L);
        eventBossBar.setScheduledTask(scheduledTask);
        return eventBossBar;
    }

    /** Remove every active boss bar (hides it from all players and cancels its timer). */
    public void removeBossBars() {
        for (ActiveBossBar activeBossBar : activeBossBars) {
            hideAndRemoveBossBar(activeBossBar);
        }
        activeBossBars.clear();
        for (EventBossBar eventBossBar : activeEventBossBars) {
            eventBossBar.remove();
        }
        activeEventBossBars.clear();
    }

    private String renderCountdownTitle(final MessageFile messageFile, final String messageKey,
                                        final long remainingSeconds) {
        Component title = messageFile.getMessage(messageKey,
                Placeholder.unparsed("time", formatTime(remainingSeconds)));
        return legacySerializer.serialize(title);
    }

    private static String formatTime(final long totalSeconds) {
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    private void hideAndRemoveBossBar(final ActiveBossBar activeBossBar) {
        if (!activeBossBars.remove(activeBossBar)) {
            return; // already removed
        }
        ScheduledTask scheduledTask = activeBossBar.getScheduledTask();
        if (scheduledTask != null) {
            scheduledTask.cancel();
        }
        BossBar bossBar = activeBossBar.getBossBar();
        bossBar.setVisible(false);
        bossBar.removeAll();
    }

    private static final class ActiveBossBar {
        private final BossBar bossBar;
        private ScheduledTask scheduledTask;

        private ActiveBossBar(final BossBar bossBar) {
            this.bossBar = bossBar;
        }

        private BossBar getBossBar() {
            return bossBar;
        }

        private ScheduledTask getScheduledTask() {
            return scheduledTask;
        }

        private void setScheduledTask(final ScheduledTask scheduledTask) {
            this.scheduledTask = scheduledTask;
        }
    }
}
