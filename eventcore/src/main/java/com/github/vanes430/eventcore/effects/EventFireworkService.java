package com.github.vanes430.eventcore.effects;

import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Firework;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * Shared firework celebrations for event plugins.
 *
 * <p>The public entry point is static so callers can start a show without
 * retaining a service instance. EventCore still owns a service instance for
 * its normal plugin lifecycle.</p>
 */
public final class EventFireworkService {

    private static final List<Color> COLOR_PALETTE = List.of(
            Color.RED, Color.ORANGE, Color.YELLOW, Color.GREEN, Color.BLUE,
            Color.PURPLE, Color.WHITE, Color.AQUA, Color.FUCHSIA, Color.LIME);

    private static final List<FireworkEffect.Type> EFFECT_TYPES = List.of(
            FireworkEffect.Type.BALL_LARGE,
            FireworkEffect.Type.BALL,
            FireworkEffect.Type.STAR,
            FireworkEffect.Type.BURST,
            FireworkEffect.Type.CREEPER);

    private final EventCorePlugin eventCorePlugin;

    public EventFireworkService(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
    }

    /** Start a show using the supplied owner; invalid or uninitialized owners return null. */
    public BukkitTask start(final JavaPlugin plugin, final Location center,
                     final long durationSeconds, final long intervalTicks,
                     final int countPerSpawn, final double radius,
                     final int minPower, final int maxPower) {
        if (plugin == null || eventCorePlugin == null) {
            return null;
        }
        return startFireworkShow(plugin, center, durationSeconds, intervalTicks,
                countPerSpawn, radius, minPower, maxPower);
    }

    /**
     * Start a repeating firework show around {@code center}.
     *
     * <p>Each spawn creates {@code countPerSpawn} randomly colored fireworks
     * within {@code radius} blocks on the X/Z axes and up to two blocks above
     * the center. The task starts immediately, stops after
     * {@code durationSeconds}, and cancels itself when the show is complete.
     * The returned task can also be cancelled by the caller.</p>
     *
     * @param plugin       plugin that owns the scheduled task
     * @param center       center location of the show; its world must be loaded
     * @param durationSeconds positive show duration in seconds
     * @param intervalTicks positive delay between spawns, in server ticks
     * @param countPerSpawn positive number of fireworks per spawn
     * @param radius non-negative horizontal spawn radius
     * @param minPower minimum firework power, inclusive
     * @param maxPower maximum firework power, inclusive; must be at least {@code minPower}
     * @return the scheduled task, or {@code null} when an argument or world is invalid
     */
    public static BukkitTask startFireworkShow(final JavaPlugin plugin, final Location center,
                                               final long durationSeconds, final long intervalTicks,
                                               final int countPerSpawn, final double radius,
                                               final int minPower, final int maxPower) {
        if (plugin == null || plugin.getServer() == null
                || plugin.getServer().getScheduler() == null
                || center == null || center.getWorld() == null
                || durationSeconds <= 0L || durationSeconds > Long.MAX_VALUE / 20L
                || intervalTicks <= 0L || countPerSpawn <= 0
                || !Double.isFinite(radius) || radius < 0.0
                || minPower < 0 || maxPower < minPower) {
            return null;
        }

        World world = center.getWorld();
        long durationTicks = durationSeconds * 20L;
        long[] elapsedTicks = {0L};
        BukkitTask[] showTask = new BukkitTask[1];
        boolean[] cancelled = {false};

        showTask[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (elapsedTicks[0] >= durationTicks || !plugin.isEnabled()) {
                cancelled[0] = true;
                cancelTask(showTask[0]);
                return;
            }

            for (int index = 0; index < countPerSpawn; index++) {
                spawnFirework(world, center, radius, minPower, maxPower);
            }

            // Saturate at the duration instead of overflowing for very large intervals.
            if (intervalTicks >= durationTicks - elapsedTicks[0]) {
                elapsedTicks[0] = durationTicks;
            } else {
                elapsedTicks[0] += intervalTicks;
            }
            if (elapsedTicks[0] >= durationTicks) {
                cancelled[0] = true;
                cancelTask(showTask[0]);
            }
        }, 0L, intervalTicks);

        // Also handle schedulers that execute the first run before returning the task.
        if (cancelled[0]) {
            cancelTask(showTask[0]);
        }
        return showTask[0];
    }

    private static void spawnFirework(final World world, final Location center,
                                      final double radius, final int minPower,
                                      final int maxPower) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double offsetX = (random.nextDouble() - 0.5) * 2.0 * radius;
        double offsetZ = (random.nextDouble() - 0.5) * 2.0 * radius;
        double offsetY = random.nextDouble() * 2.0;
        Location spawnLocation = center.clone().add(offsetX, offsetY, offsetZ);

        Firework firework = world.spawn(spawnLocation, Firework.class);
        FireworkMeta meta = firework.getFireworkMeta();
        int effectCount = random.nextBoolean() ? 1 : 2;
        for (int index = 0; index < effectCount; index++) {
            Color primary = COLOR_PALETTE.get(random.nextInt(COLOR_PALETTE.size()));
            Color fade = COLOR_PALETTE.get(random.nextInt(COLOR_PALETTE.size()));
            FireworkEffect.Type type = EFFECT_TYPES.get(random.nextInt(EFFECT_TYPES.size()));
            meta.addEffect(FireworkEffect.builder()
                    .with(type)
                    .withColor(primary)
                    .withFade(fade)
                    .flicker(random.nextBoolean())
                    .trail(random.nextBoolean())
                    .build());
        }

        int power = (int) random.nextLong(minPower, (long) maxPower + 1L);
        meta.setPower(power);
        firework.setFireworkMeta(meta);
        world.playSound(spawnLocation, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH,
                1.0f, 0.8f + random.nextFloat() * 0.4f);
    }

    private static void cancelTask(final BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }
}
