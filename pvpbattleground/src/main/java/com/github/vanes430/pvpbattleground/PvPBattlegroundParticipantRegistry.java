package com.github.vanes430.pvpbattleground;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Participant registry: living, pending-revive, and eliminated states, teams,
 * last known locations, and original display names for lobby restoration.
 */
final class PvPBattlegroundParticipantRegistry {

    static final class Participant {
        final UUID uuid;
        final String name;
        final PvPBattlegroundTeam team;
        boolean dead;
        boolean eliminated;
        boolean reviveUsed;
        Location lastKnownLocation;
        Component originalDisplayName;
        Component originalPlayerListName;

        Participant(final UUID uuid, final String name, final PvPBattlegroundTeam team) {
            this.uuid = uuid;
            this.name = name;
            this.team = team;
        }
    }

    private final PvPBattlegroundSession session;
    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final List<PvPBattlegroundTeam> teams = new ArrayList<>();
    private final List<PvPBattlegroundTeam> eliminatedTeamOrder = new ArrayList<>();

    PvPBattlegroundParticipantRegistry(final PvPBattlegroundSession session) {
        this.session = session;
    }

    /** Siapkan registri baru dengan daftar tim sesi. */
    void reset(final Collection<PvPBattlegroundTeam> sessionTeams) {
        participants.clear();
        teams.clear();
        eliminatedTeamOrder.clear();
        session.spectatorManager().reset();
        teams.addAll(sessionTeams);
    }

    /** Daftarkan spectator luar event beserta target yang ditonton. */
    void addSpectator(final UUID spectatorId, final UUID targetId) {
        session.spectatorManager().addSpectator(spectatorId, targetId);
    }

    /** Hapus spectator dari daftar (keluar perintah, quit, atau gagal teleport). */
    void removeSpectator(final UUID spectatorId) {
        session.spectatorManager().removeSpectator(spectatorId);
    }

    boolean isSpectator(final UUID spectatorId) {
        return session.spectatorManager().isSpectator(spectatorId);
    }

    int spectatorCount() {
        return session.spectatorManager().spectatorCount();
    }

    UUID spectatorTarget(final UUID spectatorId) {
        return session.spectatorManager().spectatorTarget(spectatorId);
    }

    List<Player> onlineSpectators() {
        return session.spectatorManager().onlineSpectators();
    }

    void registerParticipant(final Player player, final PvPBattlegroundTeam team) {
        Participant participant = new Participant(player.getUniqueId(), player.getName(), team);
        participant.lastKnownLocation = player.getLocation().clone();
        participants.put(player.getUniqueId(), participant);
    }

    Participant getParticipant(final UUID uuid) {
        return participants.get(uuid);
    }

    Participant getParticipant(final Player player) {
        return player == null ? null : participants.get(player.getUniqueId());
    }

    Collection<Participant> allParticipants() {
        return participants.values();
    }

    List<PvPBattlegroundTeam> teams() {
        return teams;
    }

    void recordTeamEliminated(final PvPBattlegroundTeam team) {
        if (team != null && !eliminatedTeamOrder.contains(team)) {
            eliminatedTeamOrder.add(team);
        }
    }

    List<PvPBattlegroundTeam> getEliminatedTeamOrder() {
        return new ArrayList<>(eliminatedTeamOrder);
    }

    List<Participant> teamParticipants(final PvPBattlegroundTeam team) {
        List<Participant> list = new ArrayList<>();
        for (Participant participant : participants.values()) {
            if (participant.team == team) {
                list.add(participant);
            }
        }
        return list;
    }

    /** Living team members (not awaiting a revive and not eliminated). */
    int teamAliveCount(final PvPBattlegroundTeam team) {
        int count = 0;
        for (Participant participant : participants.values()) {
            if (participant.team == team && !participant.dead && !participant.eliminated) {
                count++;
            }
        }
        return count;
    }

    /** Jumlah tim yang belum gugur. */
    int teamsLeft() {
        int count = 0;
        for (PvPBattlegroundTeam team : teams) {
            if (!team.isEliminated()) {
                count++;
            }
        }
        return count;
    }

    PvPBattlegroundTeam lastTeamStanding() {
        for (PvPBattlegroundTeam team : teams) {
            if (!team.isEliminated()) {
                return team;
            }
        }
        return null;
    }

    List<Player> onlineParticipants() {
        List<Player> players = new ArrayList<>();
        for (Participant participant : participants.values()) {
            Player player = Bukkit.getPlayer(participant.uuid);
            if (player != null && player.isOnline()) {
                players.add(player);
            }
        }
        return players;
    }

    List<Player> onlineAlivePlayers() {
        List<Player> players = new ArrayList<>();
        for (Participant participant : participants.values()) {
            if (participant.dead || participant.eliminated) {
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

    void markDead(final UUID uuid) {
        Participant participant = participants.get(uuid);
        if (participant != null) {
            participant.dead = true;
        }
    }

    void markRevived(final UUID uuid) {
        Participant participant = participants.get(uuid);
        if (participant != null) {
            participant.dead = false;
        }
    }

    void markEliminated(final UUID uuid) {
        Participant participant = participants.get(uuid);
        if (participant != null) {
            participant.eliminated = true;
            participant.dead = false;
        }
    }

    /** Player has not used the single revive (for the scoreboard). */
    boolean hasReviveAvailable(final UUID uuid) {
        Participant participant = participants.get(uuid);
        return participant != null && !participant.eliminated && !participant.reviveUsed;
    }

    void markReviveUsed(final UUID uuid) {
        Participant participant = participants.get(uuid);
        if (participant != null) {
            participant.reviveUsed = true;
        }
    }

    void putLastKnownLocation(final UUID uuid, final Location location) {
        Participant participant = participants.get(uuid);
        if (participant != null && location != null) {
            participant.lastKnownLocation = location.clone();
        }
    }

    Location getLastKnownLocation(final UUID uuid) {
        Participant participant = participants.get(uuid);
        return participant == null ? null : participant.lastKnownLocation;
    }

    String nameOf(final UUID uuid) {
        Participant participant = participants.get(uuid);
        return participant != null ? participant.name : "-";
    }

    /** Semua pemain yang harus keluar dari dunia event saat pembersihan. */
    List<Player> playersToMoveToLobby() {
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
        for (Player player : onlineSpectators()) {
            if (!players.contains(player)) {
                players.add(player);
            }
        }
        return players;
    }

    /** Kembalikan pemain ke kondisi normal setelah tiba di lobi. */
    void finalizePlayerAtLobby(final Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Participant participant = participants.get(player.getUniqueId());
        if (participant != null) {
            if (participant.originalDisplayName != null) {
                player.displayName(participant.originalDisplayName);
            }
            if (participant.originalPlayerListName != null) {
                player.playerListName(participant.originalPlayerListName);
            }
        }
        player.setGameMode(GameMode.SURVIVAL);
        player.getActivePotionEffects().forEach(effect ->
                player.removePotionEffect(effect.getType()));
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        player.setHealth(20.0);
        player.setFoodLevel(20);
        player.getInventory().clear();
        session.spectatorManager().removeSpectator(player.getUniqueId());
    }
}
