package com.github.vanes430.pvpbattleground.team;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** Satu tim bertanding: nama, kapten, anggota, warna identitas, dan status gugur. */
public final class PvPBattlegroundTeam {

    /** Warna identitas tim (dipakai untuk nametag/tablist dan daftar tim). */
    public enum Color {
        RED(NamedTextColor.RED),
        BLUE(NamedTextColor.BLUE),
        GREEN(NamedTextColor.GREEN),
        YELLOW(NamedTextColor.YELLOW),
        AQUA(NamedTextColor.AQUA),
        LIGHT_PURPLE(NamedTextColor.LIGHT_PURPLE),
        GOLD(NamedTextColor.GOLD),
        DARK_GREEN(NamedTextColor.DARK_GREEN);

        private final NamedTextColor namedTextColor;

        Color(final NamedTextColor namedTextColor) {
            this.namedTextColor = namedTextColor;
        }

        public NamedTextColor getNamedTextColor() {
            return namedTextColor;
        }
    }

    private final int id;
    private final String name;
    private final Set<UUID> members = new LinkedHashSet<>();
    private final Color color;
    private UUID leader;
    private boolean eliminated;
    private Location spawnLocation;

    public PvPBattlegroundTeam(final int id, final String name, final UUID leader,
                               final Color color) {
        this.id = id;
        this.name = name;
        this.leader = leader;
        this.color = color;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public UUID getLeader() {
        return leader;
    }

    public void setLeader(final UUID leader) {
        this.leader = leader;
    }

    public Set<UUID> getMembers() {
        return Collections.unmodifiableSet(members);
    }

    public boolean addMember(final UUID uuid) {
        return members.add(uuid);
    }

    public boolean removeMember(final UUID uuid) {
        return members.remove(uuid);
    }

    public boolean hasMember(final UUID uuid) {
        return members.contains(uuid);
    }

    public int size() {
        return members.size();
    }

    public boolean isEmpty() {
        return members.isEmpty();
    }

    public Color getColor() {
        return color;
    }

    public boolean isEliminated() {
        return eliminated;
    }

    public void setEliminated(final boolean eliminated) {
        this.eliminated = eliminated;
    }

    public Location getSpawnLocation() {
        return spawnLocation;
    }

    public void setSpawnLocation(final Location spawnLocation) {
        this.spawnLocation = spawnLocation;
    }
}
