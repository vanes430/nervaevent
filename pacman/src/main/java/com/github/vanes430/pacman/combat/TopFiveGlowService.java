package com.github.vanes430.pacman.combat;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import com.github.vanes430.pacman.session.PacmanSession;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-viewer PacketEvents glow service for Pacman:
 * <ul>
 *   <li>Targets that the viewer can eat ({@code viewerSize >= targetSize * eatMinSizeRatio})
 *       glow <b>RED</b> via a per-viewer virtual PacketEvents team.</li>
 *   <li>Top 5 largest alive players glow normally (white/default) for viewers who cannot eat them.</li>
 *   <li>All other players do not glow.</li>
 * </ul>
 */
public final class TopFiveGlowService {

    private static final String RED_TEAM_NAME = "pacman_edible";
    private static final byte ENTITY_FLAGS_GLOWING = 0x40;

    private final PacmanSession session;
    private final Map<UUID, Set<String>> redMembersByViewer = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> glowingByViewer = new ConcurrentHashMap<>();
    private final Map<Integer, UUID> entityIdToUuid = new ConcurrentHashMap<>();
    private final Set<UUID> teamCreatedForViewer = ConcurrentHashMap.newKeySet();
    private PacketListenerAbstract packetListener;
    private BukkitTask task;

    public TopFiveGlowService(final PacmanSession session) {
        this.session = session;
    }

    public void start() {
        registerPacketListener();
        long interval = session.settings().getGlowIntervalTicks();
        task = Bukkit.getScheduler().runTaskTimer(session.plugin(), this::refresh, interval, interval);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        unregisterPacketListener();
        clearAll();
    }

    public void renewPlayer(final Player player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        glowingByViewer.remove(uuid);
        for (Set<UUID> targets : glowingByViewer.values()) {
            targets.remove(uuid);
        }
        for (Map.Entry<UUID, Set<String>> entry : redMembersByViewer.entrySet()) {
            entry.getValue().remove(name);
        }
        entityIdToUuid.put(player.getEntityId(), uuid);
        refresh();
    }

    public void refresh() {
        if (!session.isRunning()) {
            return;
        }
        int topCount = session.settings().getGlowTopCount();
        double minRatio = session.settings().getEatMinSizeRatio();
        List<Player> alive = session.onlineAlivePlayers();
        entityIdToUuid.clear();
        for (Player p : alive) {
            entityIdToUuid.put(p.getEntityId(), p.getUniqueId());
        }
        alive.sort(Comparator.comparingDouble(
                (Player p) -> session.sizeService().getSize(p.getUniqueId())).reversed());

        Set<UUID> topFive = new HashSet<>();
        for (int i = 0; i < Math.min(topCount, alive.size()); i++) {
            topFive.add(alive.get(i).getUniqueId());
        }

        for (Player viewer : alive) {
            UUID viewerId = viewer.getUniqueId();
            double viewerSize = session.sizeService().getSize(viewerId);
            Set<String> previousRed = redMembersByViewer.computeIfAbsent(viewerId, k -> ConcurrentHashMap.newKeySet());
            Set<UUID> previousGlow = glowingByViewer.computeIfAbsent(viewerId, k -> ConcurrentHashMap.newKeySet());

            Set<String> desiredRed = new HashSet<>();
            Set<UUID> desiredGlow = new HashSet<>();

            for (Player target : alive) {
                UUID targetId = target.getUniqueId();
                if (targetId.equals(viewerId)) {
                    continue;
                }
                double targetSize = session.sizeService().getSize(targetId);
                boolean edible = viewerSize >= targetSize * minRatio;
                if (edible) {
                    desiredRed.add(target.getName());
                    desiredGlow.add(targetId);
                } else if (topFive.contains(targetId)) {
                    desiredGlow.add(targetId);
                }
            }

            if (!desiredRed.isEmpty() && teamCreatedForViewer.add(viewerId)) {
                sendTeamCreate(viewer, desiredRed);
                previousRed.clear();
                previousRed.addAll(desiredRed);
            } else if (teamCreatedForViewer.contains(viewerId)) {
                List<String> toRemove = new ArrayList<>();
                for (String name : previousRed) {
                    if (!desiredRed.contains(name)) {
                        toRemove.add(name);
                    }
                }
                List<String> toAdd = new ArrayList<>();
                for (String name : desiredRed) {
                    if (!previousRed.contains(name)) {
                        toAdd.add(name);
                    }
                }
                if (!toRemove.isEmpty()) {
                    sendTeamEntities(viewer, WrapperPlayServerTeams.TeamMode.REMOVE_ENTITIES, toRemove);
                    previousRed.removeAll(toRemove);
                }
                if (!toAdd.isEmpty()) {
                    sendTeamEntities(viewer, WrapperPlayServerTeams.TeamMode.ADD_ENTITIES, toAdd);
                    previousRed.addAll(toAdd);
                }
            }

            // Update glowing metadata flags only for targets whose glow state changed.
            for (UUID targetId : new ArrayList<>(previousGlow)) {
                if (!desiredGlow.contains(targetId)) {
                    Player target = Bukkit.getPlayer(targetId);
                    if (target != null && target.isOnline()) {
                        sendGlowing(viewer, target, false);
                    }
                    previousGlow.remove(targetId);
                }
            }
            for (UUID targetId : desiredGlow) {
                if (previousGlow.add(targetId)) {
                    Player target = Bukkit.getPlayer(targetId);
                    if (target != null && target.isOnline()) {
                        sendGlowing(viewer, target, true);
                    }
                }
            }
        }
    }

    public void clearPlayer(final Player player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        // Remove virtual red team from this viewer
        if (teamCreatedForViewer.remove(uuid) && player.isOnline()) {
            sendTeamRemove(player);
        }
        redMembersByViewer.remove(uuid);
        glowingByViewer.remove(uuid);
        // Clear this player's glow/red state from every other viewer
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            UUID viewerId = viewer.getUniqueId();
            if (viewerId.equals(uuid)) {
                continue;
            }
            Set<String> red = redMembersByViewer.get(viewerId);
            if (red != null && red.remove(name) && teamCreatedForViewer.contains(viewerId)) {
                sendTeamEntities(viewer, WrapperPlayServerTeams.TeamMode.REMOVE_ENTITIES, List.of(name));
            }
            Set<UUID> glow = glowingByViewer.get(viewerId);
            if (glow != null && glow.remove(uuid) && player.isOnline()) {
                sendGlowing(viewer, player, false);
            }
        }
        if (player.isOnline()) {
            player.setGlowing(false);
        }
    }

    public void clearAll() {
        for (UUID viewerId : new ArrayList<>(teamCreatedForViewer)) {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null && viewer.isOnline()) {
                sendTeamRemove(viewer);
            }
        }
        teamCreatedForViewer.clear();
        for (Map.Entry<UUID, Set<UUID>> entry : glowingByViewer.entrySet()) {
            Player viewer = Bukkit.getPlayer(entry.getKey());
            if (viewer == null || !viewer.isOnline()) {
                continue;
            }
            for (UUID targetId : entry.getValue()) {
                Player target = Bukkit.getPlayer(targetId);
                if (target != null && target.isOnline()) {
                    sendGlowing(viewer, target, false);
                }
            }
        }
        redMembersByViewer.clear();
        glowingByViewer.clear();
        entityIdToUuid.clear();
        for (Player player : session.onlineParticipants()) {
            player.setGlowing(false);
        }
    }

    private void registerPacketListener() {
        if (packetListener != null) {
            return;
        }
        packetListener = new PacmanGlowPacketListener();
        try {
            PacketEvents.getAPI().getEventManager().registerListener(packetListener);
        } catch (RuntimeException | LinkageError ignored) {
            packetListener = null;
        }
    }

    private void unregisterPacketListener() {
        if (packetListener == null) {
            return;
        }
        try {
            PacketEvents.getAPI().getEventManager().unregisterListener(packetListener);
        } catch (RuntimeException | LinkageError ignored) {
            // PacketEvents already shut down.
        }
        packetListener = null;
    }

    private final class PacmanGlowPacketListener extends PacketListenerAbstract {

        private PacmanGlowPacketListener() {
            super(PacketListenerPriority.NORMAL);
        }

        @Override
        public void onPacketSend(final PacketSendEvent event) {
            if (!session.isRunning()) {
                return;
            }
            if (!(event.getPlayer() instanceof Player viewer)) {
                return;
            }
            UUID viewerId = viewer.getUniqueId();
            if (event.getPacketType() == PacketType.Play.Server.TEAMS) {
                Set<String> redMembers = redMembersByViewer.get(viewerId);
                if (redMembers == null || redMembers.isEmpty()) {
                    return;
                }
                WrapperPlayServerTeams wrapper = new WrapperPlayServerTeams(event);
                if (RED_TEAM_NAME.equals(wrapper.getTeamName())) {
                    return;
                }
                WrapperPlayServerTeams.TeamMode mode = wrapper.getTeamMode();
                if (mode != WrapperPlayServerTeams.TeamMode.CREATE
                        && mode != WrapperPlayServerTeams.TeamMode.ADD_ENTITIES) {
                    return;
                }
                Collection<String> players = wrapper.getPlayers();
                if (players == null || players.isEmpty()) {
                    return;
                }
                List<String> filtered = new ArrayList<>();
                boolean changed = false;
                for (String name : players) {
                    if (redMembers.contains(name)) {
                        changed = true;
                    } else {
                        filtered.add(name);
                    }
                }
                if (!changed) {
                    return;
                }
                if (mode == WrapperPlayServerTeams.TeamMode.ADD_ENTITIES && filtered.isEmpty()) {
                    event.setCancelled(true);
                    return;
                }
                wrapper.setPlayers(filtered);
                event.markForReEncode(true);
            } else if (event.getPacketType() == PacketType.Play.Server.ENTITY_METADATA) {
                Set<UUID> glowing = glowingByViewer.get(viewerId);
                if (glowing == null || glowing.isEmpty()) {
                    return;
                }
                WrapperPlayServerEntityMetadata wrapper = new WrapperPlayServerEntityMetadata(event);
                UUID targetId = entityIdToUuid.get(wrapper.getEntityId());
                if (targetId == null || !glowing.contains(targetId)) {
                    return;
                }
                List<EntityData<?>> metadata = wrapper.getEntityMetadata();
                if (metadata == null) {
                    return;
                }
                for (EntityData<?> data : metadata) {
                    if (data.getIndex() == 0 && data.getValue() instanceof Byte flags) {
                        byte updated = (byte) (flags | ENTITY_FLAGS_GLOWING);
                        if (updated != flags) {
                            @SuppressWarnings("unchecked")
                            EntityData<Byte> byteData = (EntityData<Byte>) data;
                            byteData.setValue(updated);
                            event.markForReEncode(true);
                        }
                        break;
                    }
                }
            }
        }
    }

    private static void sendGlowing(final Player viewer, final Player target, final boolean glowing) {
        byte flags = computeEntityFlags(target, glowing);
        List<EntityData<?>> metadata = List.of(new EntityData<>(0, EntityDataTypes.BYTE, flags));
        WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(target.getEntityId(), metadata);
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
        } catch (RuntimeException | LinkageError ignored) {
            // PacketEvents unavailable or viewer disconnected during send.
        }
    }

    private static byte computeEntityFlags(final Player target, final boolean glowing) {
        byte flags = 0;
        if (target.getFireTicks() > 0) {
            flags |= 0x01;
        }
        if (target.isSneaking()) {
            flags |= 0x02;
        }
        if (target.isSprinting()) {
            flags |= 0x08;
        }
        if (target.isSwimming()) {
            flags |= 0x10;
        }
        if (target.isInvisible()) {
            flags |= 0x20;
        }
        if (glowing) {
            flags |= ENTITY_FLAGS_GLOWING;
        }
        if (target.isGliding()) {
            flags |= (byte) 0x80;
        }
        return flags;
    }

    private static void sendTeamCreate(final Player viewer, final Collection<String> entities) {
        WrapperPlayServerTeams.ScoreBoardTeamInfo info = new WrapperPlayServerTeams.ScoreBoardTeamInfo(
                Component.empty(),
                Component.empty(),
                Component.empty(),
                WrapperPlayServerTeams.NameTagVisibility.ALWAYS,
                WrapperPlayServerTeams.CollisionRule.ALWAYS,
                NamedTextColor.RED,
                WrapperPlayServerTeams.OptionData.NONE);
        WrapperPlayServerTeams packet = new WrapperPlayServerTeams(
                RED_TEAM_NAME,
                WrapperPlayServerTeams.TeamMode.CREATE,
                info,
                entities);
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
        } catch (RuntimeException | LinkageError ignored) {
            // PacketEvents unavailable or viewer disconnected.
        }
    }

    private static void sendTeamEntities(final Player viewer,
                                         final WrapperPlayServerTeams.TeamMode mode,
                                         final Collection<String> entities) {
        WrapperPlayServerTeams packet = new WrapperPlayServerTeams(
                RED_TEAM_NAME,
                mode,
                (WrapperPlayServerTeams.ScoreBoardTeamInfo) null,
                entities);
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
        } catch (RuntimeException | LinkageError ignored) {
            // PacketEvents unavailable or viewer disconnected.
        }
    }

    private static void sendTeamRemove(final Player viewer) {
        WrapperPlayServerTeams packet = new WrapperPlayServerTeams(
                RED_TEAM_NAME,
                WrapperPlayServerTeams.TeamMode.REMOVE,
                (WrapperPlayServerTeams.ScoreBoardTeamInfo) null,
                List.of());
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
        } catch (RuntimeException | LinkageError ignored) {
            // PacketEvents unavailable or viewer disconnected.
        }
    }
}
