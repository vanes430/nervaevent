package com.github.vanes430.eventcore.listener;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import com.github.vanes430.eventcore.world.EssentialsSpawnService;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * Memastikan pemain yang login tidak tertahan di dunia yang salah (misalnya
 * dunia arena yang sudah dihapus). Jika dunia pemain bukan dunia spawn, pemain
 * dipindahkan ke lokasi spawn setelah jeda singkat.
 * <p>
 * Teleport dijalankan pada prioritas MONITOR dengan jeda (spawn-check.delay-ticks)
 * lalu mengecek ulang dunia pemain saat eksekusi. Dengan begitu bila EssentialsX
 * (misalnya {@code spawn-on-join} atau {@code /spawn}) sudah memindahkan pemain
 * ke dunia spawn lebih dulu, listener ini tidak melakukan teleport kedua.
 */
public final class SpawnCheckListener implements Listener {

    private final EventCorePlugin eventCorePlugin;
    private final EssentialsSpawnService essentialsSpawnService;
    private final boolean enabled;
    private final String configuredSpawnWorld;
    private final int delayTicks;

    public SpawnCheckListener(final EventCorePlugin eventCorePlugin,
                              final EssentialsSpawnService essentialsSpawnService,
                              final boolean enabled,
                              final String configuredSpawnWorld,
                              final int delayTicks) {
        this.eventCorePlugin = eventCorePlugin;
        this.essentialsSpawnService = essentialsSpawnService;
        this.enabled = enabled;
        this.configuredSpawnWorld = configuredSpawnWorld;
        this.delayTicks = Math.max(0, delayTicks);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(final PlayerJoinEvent event) {
        if (!enabled) {
            return;
        }
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(eventCorePlugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            Location spawnLocation = resolveSpawnLocation();
            if (spawnLocation == null || spawnLocation.getWorld() == null) {
                return;
            }
            // Sudah di dunia spawn (termasuk bila EssentialsX sudah memindahkan
            // pemain saat join) → biarkan apa adanya, tapi tetap bersihkan sisa state
            // pasca-event (glow/scale/spectator non-admin).
            if (player.getWorld().equals(spawnLocation.getWorld())) {
                resetPostEventState(player);
                return;
            }
            player.teleport(spawnLocation);
            player.getInventory().clear();
            player.setItemOnCursor(null);
            resetPostEventState(player);
        }, delayTicks);
    }

    private void resetPostEventState(final Player player) {
        if (player.isGlowing()) {
            player.setGlowing(false);
        }
        AttributeInstance scale = player.getAttribute(Attribute.SCALE);
        if (scale != null && scale.getBaseValue() != 1.0) {
            scale.setBaseValue(1.0);
        }
        if (!player.hasPermission("eventcore.admin") && player.getGameMode() == GameMode.SPECTATOR) {
            player.setGameMode(GameMode.SURVIVAL);
        }
    }

    /**
     * Lokasi spawn: Essentials spawn.yml (spawns.default) bila tersedia, lalu
     * spawn-check.world, lalu dunia utama server.
     */
    private Location resolveSpawnLocation() {
        Location essentialsSpawn = essentialsSpawnService != null
                ? essentialsSpawnService.getSpawnLocation()
                : null;
        if (essentialsSpawn != null && essentialsSpawn.getWorld() != null) {
            return essentialsSpawn;
        }
        if (configuredSpawnWorld != null && !configuredSpawnWorld.isBlank()) {
            World configuredWorld = Bukkit.getWorld(configuredSpawnWorld);
            if (configuredWorld != null) {
                return configuredWorld.getSpawnLocation();
            }
        }
        World mainWorld = Bukkit.getWorlds().get(0);
        return mainWorld != null ? mainWorld.getSpawnLocation() : null;
    }
}
