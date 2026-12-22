package com.github.vanes430.risinglava.effects;

import com.github.vanes430.eventcore.EventCore;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.phase.RisingLavaLavaRiser;
import com.github.vanes430.risinglava.RisingLavaPlugin;

/**
 * Efek visual RisingLava — murni kosmetik/informasional, tidak mengubah
 * mekanik permainan:
 * <ul>
 *   <li>Partikel ambien (api di permukaan lava, abu di tepi border, lava
 *       langka) dan partikel END_ROD di sepanjang border Fase 2.</li>
 *   <li>Efek eliminasi dramatis (petir kosmetik, ledakan, cincin SOUL) dan
 *       angka damage (TextDisplay) saat terkena lava/border.</li>
 *   <li>Cuaca badai Fase 2 dan kabut (DARKNESS) opsional.</li>
 * </ul>
 * Semua fitur diatur lewat {@code config.yml} bagian {@code effects.*} dan
 * hanya memunculkan partikel dalam radius ~32 blok dari peserta online.
 */
public final class RisingLavaEffectsService {

    private static final double PARTICLE_VIEW_RADIUS = 32.0;
    private static final double PARTICLE_VIEW_RADIUS_SQUARED =
            PARTICLE_VIEW_RADIUS * PARTICLE_VIEW_RADIUS;
    private static final int AMBIENT_INTERVAL_TICKS = 5;
    private static final int BORDER_INTERVAL_TICKS = 10;
    private static final int DAMAGE_NUMBER_LIFETIME_TICKS = 20;
    private static final int FOG_INTERVAL_TICKS = 20;
    private static final int FOG_DURATION_TICKS = 60;
    private static final int SOUL_RING_PARTICLES = 10;
    private static final double RARE_LAVA_PARTICLE_CHANCE = 0.10;
    private static final double BORDER_PARTICLE_COUNT = 4.0;

    private final RisingLavaPlugin plugin;
    private final RisingLavaSettings settings;
    private final World world;
    private final int centerX;
    private final int centerZ;
    private final double arenaRadius;
    private final Supplier<List<Player>> participantsSupplier;
    private RisingLavaLavaRiser lavaRiser;
    private BukkitTask ambientTask;
    private BukkitTask borderTask;
    private int fogTickCounter;

    public RisingLavaEffectsService(final RisingLavaPlugin plugin,
                                    final RisingLavaSettings settings,
                                    final World world,
                                    final int centerX,
                                    final int centerZ,
                                    final double arenaRadius,
                                    final Supplier<List<Player>> participantsSupplier) {
        this.plugin = plugin;
        this.settings = settings;
        this.world = world;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.arenaRadius = arenaRadius;
        this.participantsSupplier = participantsSupplier;
    }

    /** Mulai partikel ambien/border dan cuaca badai selama Fase 2. */
    public void startPhase2Effects(final RisingLavaLavaRiser riser,
                                   final int phase2DurationTicks) {
        this.lavaRiser = riser;
        RisingLavaSettings.Effects effects = settings.getEffects();
        if (effects.ambientParticles() || effects.fog()) {
            ambientTask = Bukkit.getScheduler().runTaskTimer(plugin,
                    this::tickAmbient, AMBIENT_INTERVAL_TICKS, AMBIENT_INTERVAL_TICKS);
        }
        if (effects.borderParticles()) {
            borderTask = Bukkit.getScheduler().runTaskTimer(plugin,
                    this::tickBorderParticles, BORDER_INTERVAL_TICKS, BORDER_INTERVAL_TICKS);
        }
        startStorm(phase2DurationTicks);
    }

    /** Hentikan semua task efek dan bersihkan cuaca. */
    public void stop() {
        if (ambientTask != null) {
            ambientTask.cancel();
            ambientTask = null;
        }
        if (borderTask != null) {
            borderTask.cancel();
            borderTask = null;
        }
        lavaRiser = null;
        stopStorm();
    }

    /** Efek eliminasi dramatis: petir kosmetik, ledakan, dan cincin SOUL. */
    public void playEliminationEffects(final Location location) {
        if (!settings.getEffects().eliminationEffects() || location == null) {
            return;
        }
        World effectWorld = location.getWorld();
        if (effectWorld == null) {
            return;
        }
        effectWorld.strikeLightningEffect(location);
        effectWorld.spawnParticle(Particle.EXPLOSION_EMITTER, location, 1);
        for (int index = 0; index < SOUL_RING_PARTICLES; index++) {
            double angle = (Math.PI * 2.0 / SOUL_RING_PARTICLES) * index;
            Location ringLocation = location.clone().add(
                    Math.cos(angle), 0.5, Math.sin(angle));
            effectWorld.spawnParticle(Particle.SOUL, ringLocation, 1);
        }
    }

    /** Efek mual singkat sebagai perkiraan guncangan layar saat tereliminasi. */
    public void applyEliminationNausea(final Player player) {
        if (!settings.getEffects().eliminationEffects() || player == null || !player.isOnline()) {
            return;
        }
        player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 40, 0));
    }

    /** Tampilkan angka damage melayang (TextDisplay) di atas pemain. */
    public void showDamageNumber(final Player player, final double damage, final boolean lava) {
        if (!settings.getEffects().damageNumbers() || player == null || !player.isOnline()) {
            return;
        }
        if (damage <= 0.0) {
            return;
        }
        String key = lava ? "game.damage-number.lava" : "game.damage-number.border";
        String raw = plugin.getMessages().getRawMessage(key);
        Component text = EventCore.parseMiniMessage(
                raw.replace("<damage>", formatDamage(damage)));
        Location location = player.getLocation().clone().add(0.0, 2.0, 0.0);
        TextDisplay display = player.getWorld().spawn(location, TextDisplay.class, entity -> {
            entity.text(text);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setShadowed(true);
            entity.setSeeThrough(false);
            entity.setPersistent(false);
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (display.isValid()) {
                display.remove();
            }
        }, DAMAGE_NUMBER_LIFETIME_TICKS);
    }

    // ------------------------------------------------------------------
    // Task partikel
    // ------------------------------------------------------------------

    private void tickAmbient() {
        if (!plugin.isEnabled()) {
            stop();
            return;
        }
        List<Player> participants = participantsSupplier.get();
        if (participants.isEmpty()) {
            return;
        }
        RisingLavaSettings.Effects effects = settings.getEffects();
        if (effects.ambientParticles() && lavaRiser != null) {
            double density = effects.particleDensity();
            int flameCount = scaledCount(density);
            for (int index = 0; index < flameCount; index++) {
                Location location = randomLavaSurfaceLocation(participants);
                if (location == null) {
                    continue;
                }
                Particle particle = ThreadLocalRandom.current().nextBoolean()
                        ? Particle.FLAME : Particle.SMALL_FLAME;
                world.spawnParticle(particle, location, 1);
            }
            int ashCount = scaledCount(density);
            for (int index = 0; index < ashCount; index++) {
                Location location = randomBorderEdgeLocation(participants);
                if (location == null) {
                    continue;
                }
                world.spawnParticle(Particle.ASH, location, 1);
            }
            if (ThreadLocalRandom.current().nextDouble() < RARE_LAVA_PARTICLE_CHANCE) {
                Location location = randomLavaSurfaceLocation(participants);
                if (location != null) {
                    world.spawnParticle(Particle.LAVA, location, 1);
                }
            }
        }
        if (effects.fog()) {
            fogTickCounter += AMBIENT_INTERVAL_TICKS;
            if (fogTickCounter >= FOG_INTERVAL_TICKS) {
                fogTickCounter = 0;
                for (Player player : participants) {
                    if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
                        continue;
                    }
                    player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS,
                            FOG_DURATION_TICKS, 0, true, false, true));
                }
            }
        }
    }

    private void tickBorderParticles() {
        if (!plugin.isEnabled()) {
            stop();
            return;
        }
        List<Player> participants = participantsSupplier.get();
        if (participants.isEmpty()) {
            return;
        }
        double density = settings.getEffects().particleDensity();
        int count = scaledCount(BORDER_PARTICLE_COUNT * density);
        if (count <= 0) {
            return;
        }
        WorldBorder border = world.getWorldBorder();
        Location borderCenter = border.getCenter();
        double half = Math.max(1.0, border.getSize() / 2.0);
        double baseY = averageParticipantY(participants);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int index = 0; index < count; index++) {
            double offset = (random.nextDouble() * 2.0 - 1.0) * half;
            double x;
            double z;
            switch (random.nextInt(4)) {
                case 0 -> {
                    x = borderCenter.getX() - half;
                    z = borderCenter.getZ() + offset;
                }
                case 1 -> {
                    x = borderCenter.getX() + half;
                    z = borderCenter.getZ() + offset;
                }
                case 2 -> {
                    x = borderCenter.getX() + offset;
                    z = borderCenter.getZ() - half;
                }
                default -> {
                    x = borderCenter.getX() + offset;
                    z = borderCenter.getZ() + half;
                }
            }
            Location location = new Location(world, x,
                    baseY + 1.0 + random.nextDouble() * 3.0, z);
            if (!isNearParticipant(location, participants)) {
                continue;
            }
            world.spawnParticle(Particle.END_ROD, location, 1);
        }
    }

    // ------------------------------------------------------------------
    // Cuaca
    // ------------------------------------------------------------------

    private void startStorm(final int phase2DurationTicks) {
        if (!settings.getEffects().storm()) {
            return;
        }
        int duration = Math.max(1, phase2DurationTicks);
        world.setStorm(true);
        world.setThundering(true);
        world.setWeatherDuration(duration);
        world.setThunderDuration(duration);
    }

    private void stopStorm() {
        if (!settings.getEffects().storm()) {
            return;
        }
        if (Bukkit.getWorld(world.getName()) == null) {
            return;
        }
        world.setStorm(false);
        world.setThundering(false);
        world.setWeatherDuration(0);
        world.setThunderDuration(0);
    }

    // ------------------------------------------------------------------
    // Helper lokasi & partikel
    // ------------------------------------------------------------------

    private Location randomLavaSurfaceLocation(final List<Player> participants) {
        if (lavaRiser == null) {
            return null;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double x = centerX + (random.nextDouble() * 2.0 - 1.0) * arenaRadius;
        double z = centerZ + (random.nextDouble() * 2.0 - 1.0) * arenaRadius;
        int startY = lavaRiser.getStartY();
        int maxY = lavaRiser.getMaxY();
        double y = startY + random.nextDouble() * Math.max(0, maxY - startY);
        Location location = new Location(world, x, y, z);
        return isNearParticipant(location, participants) ? location : null;
    }

    private Location randomBorderEdgeLocation(final List<Player> participants) {
        WorldBorder border = world.getWorldBorder();
        Location borderCenter = border.getCenter();
        double half = Math.max(1.0, border.getSize() / 2.0);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double offset = (random.nextDouble() * 2.0 - 1.0) * half;
        double x;
        double z;
        switch (random.nextInt(4)) {
            case 0 -> {
                x = borderCenter.getX() - half;
                z = borderCenter.getZ() + offset;
            }
            case 1 -> {
                x = borderCenter.getX() + half;
                z = borderCenter.getZ() + offset;
            }
            case 2 -> {
                x = borderCenter.getX() + offset;
                z = borderCenter.getZ() - half;
            }
            default -> {
                x = borderCenter.getX() + offset;
                z = borderCenter.getZ() + half;
            }
        }
        double y = averageParticipantY(participants) + 1.0 + random.nextDouble() * 5.0;
        Location location = new Location(world, x, y, z);
        return isNearParticipant(location, participants) ? location : null;
    }

    private double averageParticipantY(final List<Player> participants) {
        double sum = 0.0;
        int count = 0;
        for (Player player : participants) {
            if (!player.getWorld().equals(world)) {
                continue;
            }
            sum += player.getLocation().getY();
            count++;
        }
        if (count == 0) {
            return world.getHighestBlockYAt(centerX, centerZ) + 1.0;
        }
        return sum / count;
    }

    private boolean isNearParticipant(final Location location, final List<Player> participants) {
        for (Player player : participants) {
            if (!player.getWorld().equals(world)) {
                continue;
            }
            if (player.getLocation().distanceSquared(location) <= PARTICLE_VIEW_RADIUS_SQUARED) {
                return true;
            }
        }
        return false;
    }

    private static int scaledCount(final double density) {
        if (density <= 0.0) {
            return 0;
        }
        int whole = (int) Math.floor(density);
        double fraction = density - whole;
        if (fraction > 0.0 && ThreadLocalRandom.current().nextDouble() < fraction) {
            whole++;
        }
        return whole;
    }

    private static String formatDamage(final double damage) {
        if (Math.abs(damage - Math.rint(damage)) < 1.0e-6) {
            return String.valueOf((long) Math.rint(damage));
        }
        return String.format(Locale.ROOT, "%.1f", damage);
    }
}
