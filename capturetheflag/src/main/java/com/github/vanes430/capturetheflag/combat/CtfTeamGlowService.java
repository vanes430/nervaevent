package com.github.vanes430.capturetheflag.combat;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.vanes430.capturetheflag.session.CtfSession;
import com.github.vanes430.capturetheflag.team.CtfTeamService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-viewer PacketEvents teammate glow service for Capture The Flag.
 */
public final class CtfTeamGlowService {

    private static final byte ENTITY_FLAGS_GLOWING = 0x40;

    private final CtfSession session;
    private final Map<Integer, UUID> entityIdToUuid = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> glowingByViewer = new ConcurrentHashMap<>();
    private PacketListenerAbstract packetListener;

    public CtfTeamGlowService(final CtfSession session) {
        this.session = session;
    }

    public void start() {
        registerListener();
        refreshAll();
    }

    public void stop() {
        unregisterListener();
        clearAll();
    }

    public void refreshAll() {
        if (!session.isRunning()) {
            return;
        }
        entityIdToUuid.clear();
        for (Player p : session.onlineAlivePlayers()) {
            entityIdToUuid.put(p.getEntityId(), p.getUniqueId());
        }
        for (CtfTeamService.CtfTeam team : session.teamService().allTeams()) {
            List<Player> members = session.teamService().onlineMembers(team);
            for (Player viewer : members) {
                Set<UUID> targets = ConcurrentHashMap.newKeySet();
                for (Player target : members) {
                    if (target.getUniqueId().equals(viewer.getUniqueId())
                            || session.teamService().isEliminated(target.getUniqueId())
                            || team.wonSession) {
                        continue;
                    }
                    targets.add(target.getUniqueId());
                    sendGlowing(viewer, target, true);
                }
                glowingByViewer.put(viewer.getUniqueId(), targets);
            }
        }
    }

    public void clearPlayer(final Player player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        glowingByViewer.remove(uuid);
        for (Map.Entry<UUID, Set<UUID>> entry : glowingByViewer.entrySet()) {
            if (entry.getValue().remove(uuid)) {
                Player viewer = Bukkit.getPlayer(entry.getKey());
                if (viewer != null && viewer.isOnline() && player.isOnline()) {
                    sendGlowing(viewer, player, false);
                }
            }
        }
    }

    public void clearAll() {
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
        glowingByViewer.clear();
        entityIdToUuid.clear();
    }

    private void sendGlowing(final Player viewer, final Player target, final boolean glowing) {
        byte flags = computeFlags(target, glowing);
        List<EntityData<?>> metadata = List.of(new EntityData<>(0, EntityDataTypes.BYTE, flags));
        WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(target.getEntityId(), metadata);
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
        } catch (RuntimeException | LinkageError ignored) {
        }
    }

    private static byte computeFlags(final Player target, final boolean glowing) {
        byte flags = 0;
        if (target.getFireTicks() > 0) flags |= 0x01;
        if (target.isSneaking()) flags |= 0x02;
        if (target.isSprinting()) flags |= 0x08;
        if (target.isSwimming()) flags |= 0x10;
        if (target.isInvisible()) flags |= 0x20;
        if (glowing) flags |= ENTITY_FLAGS_GLOWING;
        if (target.isGliding()) flags |= (byte) 0x80;
        return flags;
    }

    private void registerListener() {
        if (packetListener != null) {
            return;
        }
        packetListener = new PacketListenerAbstract(PacketListenerPriority.NORMAL) {
            @Override
            public void onPacketSend(final PacketSendEvent event) {
                if (!session.isRunning() || event.getPacketType() != PacketType.Play.Server.ENTITY_METADATA) {
                    return;
                }
                if (!(event.getPlayer() instanceof Player viewer)) {
                    return;
                }
                Set<UUID> glowing = glowingByViewer.get(viewer.getUniqueId());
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
        };
        try {
            PacketEvents.getAPI().getEventManager().registerListener(packetListener);
        } catch (RuntimeException | LinkageError ignored) {
            packetListener = null;
        }
    }

    private void unregisterListener() {
        if (packetListener == null) {
            return;
        }
        try {
            PacketEvents.getAPI().getEventManager().unregisterListener(packetListener);
        } catch (RuntimeException | LinkageError ignored) {
        }
        packetListener = null;
    }
}
