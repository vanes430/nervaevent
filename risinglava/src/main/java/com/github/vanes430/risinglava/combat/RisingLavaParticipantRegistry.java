package com.github.vanes430.risinglava.combat;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.risinglava.session.RisingLavaSession;

/**
 * Registri peserta RisingLava: daftar peserta, urutan eliminasi, lokasi
 * terakhir yang diketahui, serta penanganan keluar/masuk kembali pemain.
 */
public final class RisingLavaParticipantRegistry {

    /** Penyebab eliminasi untuk kill feed (bukan mekanik permainan). */
    public enum EliminationCause {
        PLAYER,
        LAVA,
        BORDER,
        OTHER
    }

    public static final class Participant {
        public final UUID uuid;
        public final String name;
        public boolean eliminated;
        public boolean reviveUsed;
        public boolean respawnPending;

        public Participant(final UUID uuid, final String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }

    private final RisingLavaSession session;
    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final List<UUID> eliminationOrder = new ArrayList<>();
    private final Map<UUID, Location> lastKnownLocations = new ConcurrentHashMap<>();

    public RisingLavaParticipantRegistry(final RisingLavaSession session) {
        this.session = session;
    }

    /** Kosongkan semua data peserta sebelum sesi baru dimulai. */
    public void reset() {
        participants.clear();
        eliminationOrder.clear();
        lastKnownLocations.clear();
    }

    /** Daftarkan peserta baru beserta lokasi awal mereka. */
    public void registerPlayers(final List<Player> players) {
        for (Player player : players) {
            participants.put(player.getUniqueId(),
                    new Participant(player.getUniqueId(), player.getName()));
            lastKnownLocations.put(player.getUniqueId(), player.getLocation().clone());
        }
    }

    public boolean isEmpty() {
        return participants.isEmpty();
    }

    public Participant getParticipant(final UUID uuid) {
        return participants.get(uuid);
    }

    public Participant getParticipant(final Player player) {
        return participants.get(player.getUniqueId());
    }

    public Collection<Participant> allParticipants() {
        return participants.values();
    }

    public int aliveCount() {
        int alive = 0;
        for (Participant participant : participants.values()) {
            if (!participant.eliminated) {
                alive++;
            }
        }
        return alive;
    }

    public int eliminatedCount() {
        int eliminated = 0;
        for (Participant participant : participants.values()) {
            if (participant.eliminated) {
                eliminated++;
            }
        }
        return eliminated;
    }

    public void addElimination(final UUID uuid) {
        eliminationOrder.add(uuid);
    }

    public List<UUID> eliminationOrder() {
        return eliminationOrder;
    }

    public void putLastKnownLocation(final UUID uuid, final Location location) {
        lastKnownLocations.put(uuid, location);
    }

    public Location getLastKnownLocation(final UUID uuid) {
        return lastKnownLocations.get(uuid);
    }

    public Location getLastKnownLocationOrDefault(final UUID uuid, final Location fallback) {
        return lastKnownLocations.getOrDefault(uuid, fallback);
    }

    public String nameOf(final UUID uuid) {
        Participant participant = participants.get(uuid);
        return participant != null ? participant.name : "-";
    }

    /** Semua peserta yang sedang online (termasuk spektator tereliminasi). */
    public List<Player> onlineParticipants() {
        List<Player> players = new ArrayList<>();
        for (Participant participant : participants.values()) {
            Player player = Bukkit.getPlayer(participant.uuid);
            if (player != null && player.isOnline()) {
                players.add(player);
            }
        }
        return players;
    }

    /** Peserta yang masih hidup, tidak dalam respawn, dan berada di dunia arena. */
    public List<Player> onlineAlivePlayers() {
        List<Player> players = new ArrayList<>();
        for (Participant participant : participants.values()) {
            if (participant.eliminated || participant.respawnPending) {
                continue;
            }
            Player player = Bukkit.getPlayer(participant.uuid);
            if (player != null && player.isOnline()
                    && session.world().equals(player.getWorld())) {
                players.add(player);
            }
        }
        return players;
    }

    /** Pemain tereliminasi yang masuk kembali saat sesi berjalan menjadi spektator. */
    public void handlePlayerJoin(final PlayerJoinEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getPlayer();
        Participant participant = participants.get(player.getUniqueId());
        if (participant == null || !participant.eliminated) {
            return;
        }
        Location saved = lastKnownLocations.get(player.getUniqueId());
        Location location = (saved != null && saved.getWorld() != null
                && saved.getWorld().equals(session.world()))
                ? saved
                : fallbackArenaLocation();
        session.plugin().getServer().getScheduler().runTask(session.plugin(), () -> {
            if (!session.isRunning() || !player.isOnline()) {
                return;
            }
            player.setGameMode(GameMode.SPECTATOR);
            session.scoreboardService().showScoreboard(player);
            session.phaseController().addPlayerToBossBars(player);
            player.teleportAsync(location);
        });
    }

    /** Pemain keluar saat sesi berjalan dihitung sebagai eliminasi. */
    public void handlePlayerQuit(final PlayerQuitEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getPlayer();
        session.scoreboardService().removeGameScoreboard(player);
        session.phaseController().removePlayerFromBossBars(player);
        Participant participant = participants.get(player.getUniqueId());
        if (participant != null) {
            player.getInventory().clear();
            player.setItemOnCursor(null);
            if (player.getGameMode() == GameMode.SPECTATOR) {
                player.setSpectatorTarget(null);
                player.setGameMode(GameMode.SURVIVAL);
            }
        }
        if (participant == null || participant.eliminated) {
            return;
        }
        lastKnownLocations.put(player.getUniqueId(), player.getLocation().clone());
        session.respawnService().handleQuitElimination(player, participant);
    }

    /** Lokasi cadangan di tengah arena bila antrean lokasi kosong. */
    public Location fallbackArenaLocation() {
        int y = session.world().getHighestBlockYAt(
                session.arenaCenterX(), session.arenaCenterZ()) + 1;
        return new Location(session.world(),
                session.arenaCenterX() + 0.5, y, session.arenaCenterZ() + 0.5);
    }

    /**
     * Semua pemain yang harus keluar dari dunia event saat pembersihan:
     * semua pemain di dunia event ditambah peserta yang sedang online.
     */
    public List<Player> playersToMoveToLobby() {
        List<Player> players = new ArrayList<>();
        for (Player player : session.world().getPlayers()) {
            if (!players.contains(player)) {
                players.add(player);
            }
        }
        for (Player player : onlineParticipants()) {
            if (!players.contains(player)) {
                players.add(player);
            }
        }
        return players;
    }

    /** Kembalikan pemain ke kondisi normal setelah tiba di lobi. */
    public void finalizePlayerAtLobby(final Player player) {
        if (!player.isOnline()) {
            return;
        }
        player.setGameMode(GameMode.SURVIVAL);
        player.removePotionEffect(PotionEffectType.HASTE);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        player.setHealth(20.0);
        player.setFoodLevel(20);
        player.getInventory().clear();
    }
}
