package com.github.vanes430.pvpbattleground.combat;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;

/** Sends glowing entity metadata only between online, living teammates. */
public final class PvPBattlegroundTeamGlowService {

    private static final byte GLOWING = 0x40;
    private static final int FLAGS_INDEX = 0;

    private final PvPBattlegroundSession session;
    private final Map<UUID, GlowState> states = new ConcurrentHashMap<>();
    private final Map<Integer, UUID> targetsByEntityId = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> entityIdsByPlayer = new ConcurrentHashMap<>();

    private volatile boolean active;
    private PacketEventsAPI<?> packetEventsApi;
    private PacketListenerAbstract listener;

    public PvPBattlegroundTeamGlowService(final PvPBattlegroundSession session) {
        this.session = session;
    }

    public void start() {
        stop();
        updateAllStates();

        PacketEventsAPI<?> currentApi = PacketEvents.getAPI();
        active = true;
        if (currentApi != null) {
            packetEventsApi = currentApi;
            listener = new TeamGlowPacketListener();
            currentApi.getEventManager().registerListener(listener);
        } else {
            session.plugin().getLogger().warning(
                    "PacketEvents is unavailable; PvPBattleground team glow is disabled.");
        }
        refreshAll();
    }

    public void refreshAll() {
        if (!active) {
            return;
        }
        for (PvPBattlegroundTeam team : session.registry().teams()) {
            sendGlowToTeam(team);
        }
    }

    public void sendGlowToTeam(final PvPBattlegroundTeam team) {
        if (!active || team == null) {
            return;
        }
        List<Player> alivePlayers = new ArrayList<>();
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : session.registry().teamParticipants(team)) {
            Player player = Bukkit.getPlayer(participant.uuid);
            updateState(player, participant);
            if (isAliveOnline(player, participant)) {
                alivePlayers.add(player);
            }
        }
        for (Player target : alivePlayers) {
            for (Player viewer : alivePlayers) {
                if (!target.getUniqueId().equals(viewer.getUniqueId())) {
                    sendMetadata(target, viewer, true);
                }
            }
        }
    }

    public void refreshPlayer(final Player player) {
        if (!active || player == null) {
            return;
        }
        PvPBattlegroundParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null) {
            return;
        }
        updateState(player, participant);
        if (!isAliveOnline(player, participant)) {
            clearPlayerGlow(player);
            return;
        }
        sendGlowToTeam(participant.team);
    }

    public void clearPlayerGlow(final Player player) {
        if (!active || player == null) {
            return;
        }
        PvPBattlegroundParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        byte flags = currentFlags(player);
        states.put(uuid, new GlowState(participant.team, false, false, flags));
        if (player.isOnline()) {
            trackEntity(player);
        } else {
            untrackEntity(uuid);
        }
        for (Player viewer : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            sendMetadata(player, viewer, false);
        }
    }

    public void handlePlayerQuit(final Player player) {
        if (!active || player == null) {
            return;
        }
        clearPlayerGlow(player);
        UUID uuid = player.getUniqueId();
        states.remove(uuid);
        untrackEntity(uuid);
    }

    public void stop() {
        if (!active && packetEventsApi == null && listener == null
                && states.isEmpty() && targetsByEntityId.isEmpty()
                && entityIdsByPlayer.isEmpty()) {
            return;
        }
        active = false;
        try {
            if (packetEventsApi != null) {
                for (UUID targetId : new ArrayList<>(states.keySet())) {
                    Player target = Bukkit.getPlayer(targetId);
                    if (target == null || !target.isOnline()) {
                        continue;
                    }
                    for (Player viewer : new ArrayList<>(Bukkit.getOnlinePlayers())) {
                        sendMetadata(target, viewer, false);
                    }
                }
            }
        } finally {
            try {
                if (packetEventsApi != null && listener != null) {
                    packetEventsApi.getEventManager().unregisterListener(listener);
                }
            } finally {
                listener = null;
                packetEventsApi = null;
                states.clear();
                targetsByEntityId.clear();
                entityIdsByPlayer.clear();
            }
        }
    }

    private void updateAllStates() {
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : session.registry().allParticipants()) {
            updateState(Bukkit.getPlayer(participant.uuid), participant);
        }
    }

    private void updateState(final Player player,
                             final PvPBattlegroundParticipantRegistry.Participant participant) {
        UUID uuid = participant.uuid;
        boolean online = player != null && player.isOnline();
        boolean alive = online && isAliveOnline(player, participant);
        byte flags = online ? currentFlags(player) : 0;
        states.put(uuid, new GlowState(participant.team, alive, online, flags));
        if (online) {
            trackEntity(player);
        } else {
            untrackEntity(uuid);
        }
    }

    private static boolean isAliveOnline(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        return player != null && player.isOnline()
                && !participant.dead && !participant.eliminated
                && !participant.team.isEliminated();
    }

    private void trackEntity(final Player player) {
        UUID uuid = player.getUniqueId();
        int entityId = player.getEntityId();
        Integer previousId = entityIdsByPlayer.put(uuid, entityId);
        if (previousId != null && previousId != entityId) {
            targetsByEntityId.remove(previousId, uuid);
        }
        targetsByEntityId.put(entityId, uuid);
    }

    private void untrackEntity(final UUID uuid) {
        Integer entityId = entityIdsByPlayer.remove(uuid);
        if (entityId != null) {
            targetsByEntityId.remove(entityId, uuid);
        }
    }

    private void sendMetadata(final Player target, final Player viewer, final boolean glowing) {
        if (packetEventsApi == null || viewer == null || !viewer.isOnline()) {
            return;
        }
        byte flags = currentFlags(target);
        GlowState targetState = states.get(target.getUniqueId());
        if (targetState != null) {
            targetState.flags = flags;
        }
        flags = glowing ? (byte) (flags | GLOWING) : (byte) (flags & ~GLOWING);
        List<EntityData<?>> metadata = new ArrayList<>();
        metadata.add(new EntityData<>(FLAGS_INDEX, EntityDataTypes.BYTE, flags));
        WrapperPlayServerEntityMetadata wrapper =
                new WrapperPlayServerEntityMetadata(target.getEntityId(), metadata);
        try {
            packetEventsApi.getPlayerManager().sendPacketSilently(viewer, wrapper);
        } catch (RuntimeException exception) {
            session.plugin().getLogger().warning("Could not send team glow metadata to "
                    + viewer.getName() + ": " + exception.getMessage());
        }
    }

    private static byte currentFlags(final Player player) {
        int flags = 0;
        if (player.getFireTicks() > 0) {
            flags |= 0x01;
        }
        if (player.isSneaking()) {
            flags |= 0x02;
        }
        if (player.isSprinting()) {
            flags |= 0x08;
        }
        if (player.isSwimming()) {
            flags |= 0x10;
        }
        if (player.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            flags |= 0x20;
        }
        if (player.isGliding()) {
            flags |= 0x80;
        }
        return (byte) flags;
    }

    private final class TeamGlowPacketListener extends PacketListenerAbstract {

        private TeamGlowPacketListener() {
            super(PacketListenerPriority.NORMAL);
        }

        @Override
        public void onPacketSend(final PacketSendEvent event) {
            if (!active || event.getPacketType() != PacketType.Play.Server.ENTITY_METADATA
                    || event.getUser() == null || event.getUser().getUUID() == null) {
                return;
            }
            UUID viewerId = event.getUser().getUUID();
            WrapperPlayServerEntityMetadata wrapper;
            try {
                wrapper = new WrapperPlayServerEntityMetadata(event);
            } catch (RuntimeException ignored) {
                return;
            }
            UUID targetId = targetsByEntityId.get(wrapper.getEntityId());
            if (targetId == null) {
                return;
            }
            GlowState target = states.get(targetId);
            if (target == null) {
                return;
            }
            GlowState viewer = states.get(viewerId);
            boolean teammate = viewer != null
                    && !viewerId.equals(targetId)
                    && viewer.online && viewer.alive
                    && target.online && target.alive
                    && viewer.team == target.team;

            List<EntityData<?>> metadata = wrapper.getEntityMetadata();
            if (metadata == null) {
                return;
            }
            int flagsIndex = -1;
            EntityData<?> flagsData = null;
            for (int index = 0; index < metadata.size(); index++) {
                EntityData<?> data = metadata.get(index);
                if (data.getIndex() == FLAGS_INDEX) {
                    flagsIndex = index;
                    flagsData = data;
                    break;
                }
            }
            Byte flags = null;
            if (flagsData != null) {
                if (flagsData.getType() != EntityDataTypes.BYTE
                        || !(flagsData.getValue() instanceof Byte value)) {
                    return;
                }
                flags = value;
            }

            if (teammate) {
                byte baseFlags = flags == null ? target.flags : flags;
                target.flags = (byte) (baseFlags & ~GLOWING);
                if (flags == null || (flags & GLOWING) == 0) {
                    byte glowingFlags = (byte) (baseFlags | GLOWING);
                    setFlags(wrapper, metadata, flagsIndex, glowingFlags);
                }
                event.markForReEncode(true);
            } else if (flags != null) {
                target.flags = (byte) (flags & ~GLOWING);
                if ((flags & GLOWING) != 0) {
                    setFlags(wrapper, metadata, flagsIndex,
                            (byte) (flags & ~GLOWING));
                    event.markForReEncode(true);
                }
            }
        }

        private void setFlags(final WrapperPlayServerEntityMetadata wrapper,
                              final List<EntityData<?>> metadata,
                              final int flagsIndex,
                              final byte flags) {
            List<EntityData<?>> updated = new ArrayList<>(metadata);
            EntityData<?> flagsData =
                    new EntityData<>(FLAGS_INDEX, EntityDataTypes.BYTE, flags);
            if (flagsIndex >= 0) {
                updated.set(flagsIndex, flagsData);
            } else {
                updated.add(flagsData);
            }
            wrapper.setEntityMetadata(updated);
        }
    }

    private static final class GlowState {
        private final PvPBattlegroundTeam team;
        private final boolean online;
        private final boolean alive;
        private volatile byte flags;

        private GlowState(final PvPBattlegroundTeam team,
                          final boolean alive,
                          final boolean online,
                          final byte flags) {
            this.team = team;
            this.alive = alive;
            this.online = online;
            this.flags = flags;
        }
    }
}
