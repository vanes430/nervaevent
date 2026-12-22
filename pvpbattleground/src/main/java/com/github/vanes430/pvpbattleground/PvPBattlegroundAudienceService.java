package com.github.vanes430.pvpbattleground;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Map;

/** Penyiaran ke peserta: efek suara, kill feed, dan pengumuman tim gugur. */
final class PvPBattlegroundAudienceService {

    /** Penyebab kematian untuk pemilihan teks kill feed. */
    enum DeathCause {
        PLAYER,
        BORDER,
        OTHER
    }

    private final PvPBattlegroundSession session;

    PvPBattlegroundAudienceService(final PvPBattlegroundSession session) {
        this.session = session;
    }

    void playSoundToPlayer(final Player player, final Sound sound,
                           final float volume, final float pitch) {
        if (player == null || sound == null) {
            return;
        }
        EventCore.playSound(player, sound, volume, pitch);
    }

    void playSoundToParticipants(final Sound sound) {
        playSoundToParticipants(sound, 1.0f, 1.0f);
    }

    void playSoundToParticipants(final Sound sound, final float volume, final float pitch) {
        EventCore.playSound(session.registry().onlineParticipants(), sound, volume, pitch);
    }

    void playSoundToPlayers(final Collection<Player> players, final Sound sound,
                            final float volume, final float pitch) {
        if (players == null || sound == null) {
            return;
        }
        EventCore.playSound(players, sound, volume, pitch);
    }

    void playSoundToAllOnline(final Sound sound) {
        if (sound == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            playSoundToPlayer(player, sound, 1.0f, 1.0f);
        }
    }

    void broadcastKillFeed(final Player victim, final String victimName, final Player killer,
                           final DeathCause cause) {
        if (!session.settings().isKillfeedEnabled()) {
            return;
        }
        final String causeKey;
        if (cause == DeathCause.BORDER) {
            causeKey = "border";
        } else if (cause == DeathCause.PLAYER) {
            causeKey = "player";
        } else {
            causeKey = "other";
        }
        EventCore.broadcastKillFeed(session.registry().onlineParticipants(),
                victimName, killer, causeKey);
    }

    void broadcastTeamEliminated(final PvPBattlegroundTeam team, final int teamsLeft) {
        session.plugin().getMessages().broadcast("game.eliminated.team-broadcast", Map.of(
                "team", team.getName(),
                "teams_left", String.valueOf(teamsLeft)));
    }
}
