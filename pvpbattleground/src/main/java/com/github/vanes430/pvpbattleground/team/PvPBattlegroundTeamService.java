package com.github.vanes430.pvpbattleground.team;

import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;

/**
 * Manajemen tim PvPBattleground: tim sukarela lewat {@code /event team},
 * pengisian otomatis tim yang belum penuh, dan pembentukan tim acak saat
 * persiapan dimulai.
 */
public final class PvPBattlegroundTeamService {

    /** Hasil aksi manajemen tim untuk dipetakan ke pesan. */
    public enum TeamActionResult {
        SUCCESS,
        LOCKED,
        ALREADY_IN_TEAM,
        NOT_IN_TEAM,
        TEAM_NOT_FOUND,
        TEAM_FULL
    }

    private final PvPBattlegroundSettings settings;
    private final Map<String, PvPBattlegroundTeam> teamsByName = new LinkedHashMap<>();
    private final Map<UUID, PvPBattlegroundTeam> teamByMember = new LinkedHashMap<>();
    private boolean locked;
    private int nextTeamId = 1;
    private int nextColorIndex;

    public PvPBattlegroundTeamService(final PvPBattleGroundPlugin plugin) {
        this.settings = plugin.getSettings();
    }

    /** Kosongkan semua tim dan buka kunci untuk sesi/registrasi berikutnya. */
    public void reset() {
        teamsByName.clear();
        teamByMember.clear();
        locked = false;
        nextTeamId = 1;
        nextColorIndex = 0;
    }

    public boolean isLocked() {
        return locked;
    }

    public void lock() {
        this.locked = true;
    }

    public void unlock() {
        this.locked = false;
    }

    public PvPBattlegroundTeam getTeamOf(final UUID uuid) {
        return teamByMember.get(uuid);
    }

    public PvPBattlegroundTeam getTeamOf(final Player player) {
        return player == null ? null : teamByMember.get(player.getUniqueId());
    }

    public PvPBattlegroundTeam findTeamByName(final String teamName) {
        if (teamName == null || teamName.isBlank()) {
            return null;
        }
        return teamsByName.get(teamName.trim().toLowerCase(Locale.ROOT));
    }

    public Collection<PvPBattlegroundTeam> allTeams() {
        return Collections.unmodifiableCollection(teamsByName.values());
    }

    public List<PvPBattlegroundTeam> teamsSnapshot() {
        return new ArrayList<>(teamsByName.values());
    }

    public boolean sameTeam(final UUID first, final UUID second) {
        if (first == null || second == null) {
            return false;
        }
        PvPBattlegroundTeam firstTeam = teamByMember.get(first);
        return firstTeam != null && firstTeam == teamByMember.get(second);
    }

    /** Buat tim baru dengan nomor terkecil yang belum dipakai. */
    public TeamActionResult createTeam(final Player leader) {
        if (locked) {
            return TeamActionResult.LOCKED;
        }
        if (teamByMember.containsKey(leader.getUniqueId())) {
            return TeamActionResult.ALREADY_IN_TEAM;
        }
        PvPBattlegroundTeam team = new PvPBattlegroundTeam(
                nextTeamId++, allocateTeamName(), leader.getUniqueId(), nextColor());
        team.addMember(leader.getUniqueId());
        registerTeam(team);
        teamByMember.put(leader.getUniqueId(), team);
        return TeamActionResult.SUCCESS;
    }

    /** Gabung ke tim yang sudah ada (maksimal {@code team.size} anggota). */
    public TeamActionResult joinTeam(final Player player, final String teamName) {
        if (locked) {
            return TeamActionResult.LOCKED;
        }
        if (teamByMember.containsKey(player.getUniqueId())) {
            return TeamActionResult.ALREADY_IN_TEAM;
        }
        PvPBattlegroundTeam team = findTeamByName(teamName);
        if (team == null) {
            return TeamActionResult.TEAM_NOT_FOUND;
        }
        if (team.size() >= settings.getTeamSize()) {
            return TeamActionResult.TEAM_FULL;
        }
        team.addMember(player.getUniqueId());
        teamByMember.put(player.getUniqueId(), team);
        return TeamActionResult.SUCCESS;
    }

    /** Keluar dari tim; kapten pindah ke anggota lain atau tim dibubarkan. */
    public TeamActionResult leaveTeam(final Player player) {
        if (locked) {
            return TeamActionResult.LOCKED;
        }
        PvPBattlegroundTeam team = teamByMember.get(player.getUniqueId());
        if (team == null) {
            return TeamActionResult.NOT_IN_TEAM;
        }
        removeMember(team, player.getUniqueId());
        return TeamActionResult.SUCCESS;
    }

    /**
     * Kunci tim dan bentuk susunan final dari peserta terdaftar yang online:
     * tim sukarela yang belum penuh diisi pemain tanpa tim secara acak, sisa
     * pemain dikelompokkan menjadi tim acak berukuran {@code team.size}.
     */
    public List<PvPBattlegroundTeam> formTeams(final List<Player> registeredOnlinePlayers) {
        this.locked = true;
        Set<UUID> registeredIds = new LinkedHashSet<>();
        for (Player player : registeredOnlinePlayers) {
            registeredIds.add(player.getUniqueId());
        }

        // Buang anggota yang sudah tidak terdaftar/online.
        for (PvPBattlegroundTeam team : teamsSnapshot()) {
            for (UUID member : new ArrayList<>(team.getMembers())) {
                if (!registeredIds.contains(member)) {
                    removeMember(team, member);
                }
            }
            if (team.isEmpty()) {
                removeTeam(team);
            } else if (team.getLeader() == null || !team.hasMember(team.getLeader())) {
                team.setLeader(team.getMembers().iterator().next());
            }
        }

        List<Player> unassigned = new ArrayList<>();
        for (Player player : registeredOnlinePlayers) {
            if (!teamByMember.containsKey(player.getUniqueId())) {
                unassigned.add(player);
            }
        }
        Collections.shuffle(unassigned, ThreadLocalRandom.current());

        // Isi tim yang belum penuh (auto-fill).
        for (PvPBattlegroundTeam team : teamsSnapshot()) {
            while (team.size() < settings.getTeamSize() && !unassigned.isEmpty()) {
                Player player = unassigned.remove(unassigned.size() - 1);
                team.addMember(player.getUniqueId());
                teamByMember.put(player.getUniqueId(), team);
            }
        }

        // Sisa pemain tanpa tim dibuatkan tim berukuran team.size dengan nomor berikutnya.
        while (!unassigned.isEmpty()) {
            Player leader = unassigned.remove(unassigned.size() - 1);
            PvPBattlegroundTeam team = new PvPBattlegroundTeam(
                    nextTeamId++, allocateTeamName(), leader.getUniqueId(), nextColor());
            team.addMember(leader.getUniqueId());
            teamByMember.put(leader.getUniqueId(), team);
            while (team.size() < settings.getTeamSize() && !unassigned.isEmpty()) {
                Player member = unassigned.remove(unassigned.size() - 1);
                team.addMember(member.getUniqueId());
                teamByMember.put(member.getUniqueId(), team);
            }
            registerTeam(team);
        }
        return teamsSnapshot();
    }

    private void registerTeam(final PvPBattlegroundTeam team) {
        putTeamKey(team);
    }

    /** Nomor tim terkecil yang positif dan belum dipakai tim aktif. */
    private String allocateTeamName() {
        int number = 1;
        while (findTeamByName(String.valueOf(number)) != null) {
            number++;
        }
        return String.valueOf(number);
    }

    private void putTeamKey(final PvPBattlegroundTeam team) {
        String key = team.getName().toLowerCase(Locale.ROOT);
        PvPBattlegroundTeam existing = teamsByName.get(key);
        if (existing != null && existing != team) {
            key = key + "#" + team.getId();
            existing = teamsByName.get(key);
            if (existing != null && existing != team) {
                key = key + "#" + Integer.toHexString(System.identityHashCode(team));
                while (teamsByName.get(key) != null && teamsByName.get(key) != team) {
                    key = key + "_";
                }
            }
        }
        teamsByName.put(key, team);
    }

    private void unregisterTeam(final PvPBattlegroundTeam team) {
        teamsByName.values().remove(team);
    }

    /** Hapus pemain yang keluar dari timnya tanpa memandang status kunci. */
    public void handlePlayerQuit(final Player player) {
        if (player == null) {
            return;
        }
        PvPBattlegroundTeam team = teamByMember.get(player.getUniqueId());
        if (team == null) {
            return;
        }
        removeMember(team, player.getUniqueId());
    }

    private void removeMember(final PvPBattlegroundTeam team, final UUID member) {
        team.removeMember(member);
        teamByMember.remove(member, team);
        if (team.getLeader() != null && team.getLeader().equals(member)) {
            if (team.isEmpty()) {
                team.setLeader(null);
            } else {
                team.setLeader(team.getMembers().iterator().next());
            }
        }
        if (team.isEmpty()) {
            removeTeam(team);
        }
    }

    private void removeTeam(final PvPBattlegroundTeam team) {
        unregisterTeam(team);
        for (UUID member : team.getMembers()) {
            teamByMember.remove(member, team);
        }
    }

    private PvPBattlegroundTeam.Color nextColor() {
        PvPBattlegroundTeam.Color[] colors = PvPBattlegroundTeam.Color.values();
        return colors[nextColorIndex++ % colors.length];
    }

    /** Pemain terdaftar yang belum masuk tim mana pun. */
    public int unassignedRegisteredCount(final Collection<? extends Player> onlinePlayers) {
        int count = 0;
        for (Player player : onlinePlayers) {
            if (com.github.vanes430.eventcore.EventCore.isPlayerRegistered(player)
                    && !teamByMember.containsKey(player.getUniqueId())) {
                count++;
            }
        }
        return count;
    }
}
