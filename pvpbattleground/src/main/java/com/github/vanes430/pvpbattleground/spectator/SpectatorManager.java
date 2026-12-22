package com.github.vanes430.pvpbattleground.spectator;

import com.github.vanes430.eventcore.EventCore;
import org.geysermc.floodgate.api.FloodgateApi;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;

/**
 * Manages outer-event spectators, spectator targets, and Floodgate
 * availability checks for a PvPBattleground session.
 */
public final class SpectatorManager {

    private final PvPBattlegroundSession session;
    /** Spectator luar event: UUID spectator → UUID target acak yang sedang ditonton. */
    private final Map<UUID, UUID> spectators = new LinkedHashMap<>();

    public SpectatorManager(final PvPBattlegroundSession session) {
        this.session = session;
    }

    /** Hapus daftar spectator saat sesi baru disiapkan. */
    public void reset() {
        spectators.clear();
    }

    /** Daftarkan spectator luar event beserta target yang ditonton. */
    public void addSpectator(final UUID spectatorId, final UUID targetId) {
        spectators.put(spectatorId, targetId);
    }

    /** Hapus spectator dari daftar (keluar perintah, quit, atau gagal teleport). */
    public void removeSpectator(final UUID spectatorId) {
        spectators.remove(spectatorId);
    }

    public boolean isSpectator(final UUID spectatorId) {
        return spectators.containsKey(spectatorId);
    }

    public int spectatorCount() {
        return spectators.size();
    }

    public UUID spectatorTarget(final UUID spectatorId) {
        return spectators.get(spectatorId);
    }

    public List<Player> onlineSpectators() {
        List<Player> players = new ArrayList<>();
        for (UUID spectatorId : spectators.keySet()) {
            Player player = Bukkit.getPlayer(spectatorId);
            if (player != null && player.isOnline()) {
                players.add(player);
            }
        }
        return players;
    }

    /**
     * Validasi pra-syarat masuk spectator tanpa memilih target atau teleport.
     * Dipakai bersama oleh {@link #joinSpectator(Player)} dan saran perintah.
     */
    public PvPBattlegroundSession.SpectatorResult.SpectatorStatus checkSpectatorJoin(
            final Player player) {
        PvPBattlegroundSettings settings = session.settings();
        if (settings.isSpectatorRequireFloodgate() && !isFloodgateAvailable()) {
            return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.FLOODGATE_REQUIRED;
        }
        if (!session.isRunning()) {
            return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.EVENT_NOT_RUNNING;
        }
        if (!settings.isSpectatorEnabled()) {
            return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.DISABLED;
        }
        if (!settings.isSpectatorAllowFloodgate() && isFloodgatePlayer(player)) {
            return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.FLOODGATE_DENIED;
        }
        if (session.registry().getParticipant(player) != null
                || EventCore.isPlayerRegistered(player)) {
            return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.ALREADY_IN_EVENT;
        }
        boolean alreadySpectator = isSpectator(player.getUniqueId());
        if (!alreadySpectator
                && spectatorCount() >= settings.getSpectatorMaxCount()) {
            return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.FULL;
        }
        List<Player> alivePlayers = session.registry().onlineAlivePlayers();
        if (alivePlayers.isEmpty()) {
            return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.NO_TARGET;
        }
        return PvPBattlegroundSession.SpectatorResult.SpectatorStatus.SUCCESS;
    }

    /**
     * Masukkan pemain non-peserta sebagai spectator event yang sedang berjalan:
     * validasi lewat {@link #checkSpectatorJoin(Player)}, lalu teleport ke lokasi
     * pemain hidup acak di arena dengan mode SPECTATOR.
     */
    public PvPBattlegroundSession.SpectatorResult joinSpectator(final Player player) {
        PvPBattlegroundSession.SpectatorResult.SpectatorStatus status =
                checkSpectatorJoin(player);
        if (status != PvPBattlegroundSession.SpectatorResult.SpectatorStatus.SUCCESS) {
            return PvPBattlegroundSession.SpectatorResult.of(status);
        }
        List<Player> alivePlayers = session.registry().onlineAlivePlayers();
        Player target = alivePlayers.get(
                ThreadLocalRandom.current().nextInt(alivePlayers.size()));
        addSpectator(player.getUniqueId(), target.getUniqueId());
        player.setGameMode(GameMode.SPECTATOR);
        player.setSpectatorTarget(null);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        PvPBattleGroundPlugin plugin = session.plugin();
        player.teleportAsync(target.getLocation()).whenComplete((success, error) ->
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (!session.isRunning() || !player.isOnline()
                            || !isSpectator(player.getUniqueId())) {
                        return;
                    }
                    if (error != null || !Boolean.TRUE.equals(success)) {
                        removeSpectator(player.getUniqueId());
                        player.setGameMode(GameMode.SURVIVAL);
                        plugin.getMessages().sendMessage(player,
                                "game.spectator.teleport-failed");
                    }
                }));
        return new PvPBattlegroundSession.SpectatorResult(
                PvPBattlegroundSession.SpectatorResult.SpectatorStatus.SUCCESS, target);
    }

    /** Keluarkan spectator dari mode spectator dan kembalikan ke lobi. */
    public PvPBattlegroundSession.SpectatorResult leaveSpectator(final Player player) {
        if (!session.isRunning()) {
            return PvPBattlegroundSession.SpectatorResult.of(
                    PvPBattlegroundSession.SpectatorResult.SpectatorStatus.EVENT_NOT_RUNNING);
        }
        if (!isSpectator(player.getUniqueId())) {
            return PvPBattlegroundSession.SpectatorResult.of(
                    PvPBattlegroundSession.SpectatorResult.SpectatorStatus.NOT_SPECTATING);
        }
        removeSpectator(player.getUniqueId());
        player.setSpectatorTarget(null);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        Location lobby = session.arenaService().getLobbyLocation();
        PvPBattleGroundPlugin plugin = session.plugin();
        player.teleportAsync(lobby).whenComplete((success, error) ->
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    player.setGameMode(GameMode.SURVIVAL);
                    player.setFireTicks(0);
                    player.setFallDistance(0.0f);
                }));
        return PvPBattlegroundSession.SpectatorResult.of(
                PvPBattlegroundSession.SpectatorResult.SpectatorStatus.SUCCESS);
    }

    /**
     * Cek apakah plugin Floodgate terpasang dan API-nya dapat diakses.
     * Bila plugin tidak ada atau API melempar error, Floodgate dianggap tidak tersedia.
     */
    public static boolean isFloodgateAvailable() {
        try {
            if (Bukkit.getPluginManager().getPlugin("Floodgate") == null) {
                return false;
            }
            return FloodgateApi.getInstance() != null;
        } catch (Throwable ignored) {
            // Plugin Floodgate tidak terpasang/aktif atau API gagal: tidak tersedia.
            return false;
        }
    }

    /**
     * Deteksi pemain Bedrock (Geyser/Floodgate) hanya melalui API Floodgate.
     * Tidak memakai pola prefix UUID karena dapat menghasilkan false positive.
     * Bila API tidak tersedia atau gagal, pemain dianggap Java biasa.
     */
    public static boolean isFloodgatePlayer(final Player player) {
        if (player == null) {
            return false;
        }
        try {
            FloodgateApi api = FloodgateApi.getInstance();
            return api != null && api.isFloodgatePlayer(player.getUniqueId());
        } catch (Throwable ignored) {
            // Plugin Floodgate tidak terpasang/aktif: anggap pemain Java biasa.
            return false;
        }
    }
}
