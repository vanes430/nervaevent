package com.github.vanes430.capturetheflag.team;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages teams of 3 for Capture The Flag: creation, membership, friendly-fire
 * checks, alive counts, and session-winning team tracking.
 */
public final class CtfTeamService {

    private static final String[] TEAM_COLORS = {
            "<red>", "<blue>", "<green>", "<yellow>", "<aqua>", "<light_purple>", "<gold>", "<white>"
    };

    public static final class CtfTeam {
        public final int id;
        public final String name;
        public final String colorTag;
        public final Set<UUID> members = new LinkedHashSet<>();
        public boolean wonSession;
        public int placement;

        public CtfTeam(final int id, final String name, final String colorTag) {
            this.id = id;
            this.name = name;
            this.colorTag = colorTag;
        }
    }

    private final Map<Integer, CtfTeam> teams = new LinkedHashMap<>();
    private final Map<UUID, CtfTeam> playerToTeam = new LinkedHashMap<>();
    private final Set<UUID> eliminated = new LinkedHashSet<>();

    public void assignTeams(final List<Player> players, final int teamSize) {
        clear();
        int size = Math.max(1, teamSize);
        List<Player> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled);
        int teamId = 0;
        CtfTeam current = null;
        for (Player player : shuffled) {
            if (current == null || current.members.size() >= size) {
                teamId++;
                String color = TEAM_COLORS[(teamId - 1) % TEAM_COLORS.length];
                current = new CtfTeam(teamId, "Tim " + teamId, color);
                teams.put(teamId, current);
            }
            current.members.add(player.getUniqueId());
            playerToTeam.put(player.getUniqueId(), current);
        }
    }

    public void clear() {
        teams.clear();
        playerToTeam.clear();
        eliminated.clear();
    }

    public Collection<CtfTeam> allTeams() {
        return teams.values();
    }

    public CtfTeam getTeam(final UUID playerId) {
        return playerToTeam.get(playerId);
    }

    public boolean sameTeam(final UUID a, final UUID b) {
        CtfTeam ta = playerToTeam.get(a);
        CtfTeam tb = playerToTeam.get(b);
        return ta != null && ta == tb;
    }

    public void markEliminated(final UUID playerId) {
        eliminated.add(playerId);
    }

    public boolean isEliminated(final UUID playerId) {
        return eliminated.contains(playerId);
    }

    public int aliveMemberCount(final CtfTeam team) {
        if (team == null || team.wonSession) {
            return 0;
        }
        int count = 0;
        for (UUID uuid : team.members) {
            if (!eliminated.contains(uuid)) {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    count++;
                }
            }
        }
        return count;
    }

    public List<CtfTeam> activeTeams() {
        List<CtfTeam> active = new ArrayList<>();
        for (CtfTeam team : teams.values()) {
            if (!team.wonSession && aliveMemberCount(team) > 0) {
                active.add(team);
            }
        }
        return active;
    }

    public int activeTeamCount() {
        return activeTeams().size();
    }

    public List<Player> onlineMembers(final CtfTeam team) {
        List<Player> list = new ArrayList<>();
        if (team == null) {
            return list;
        }
        for (UUID uuid : team.members) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) {
                list.add(p);
            }
        }
        return list;
    }
}
