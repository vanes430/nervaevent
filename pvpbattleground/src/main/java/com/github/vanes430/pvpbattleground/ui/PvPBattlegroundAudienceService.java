package com.github.vanes430.pvpbattleground.ui;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Map;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;

/** Penyiaran ke peserta: efek suara, kill feed, dan pengumuman tim gugur. */
public final class PvPBattlegroundAudienceService {

    /** Penyebab kematian untuk pemilihan teks kill feed. */
    public enum DeathCause {
        PLAYER,
        BORDER,
        OTHER
    }

    private final PvPBattlegroundSession session;

    public PvPBattlegroundAudienceService(final PvPBattlegroundSession session) {
        this.session = session;
    }

    public void playSoundToPlayer(final Player player, final Sound sound,
                           final float volume, final float pitch) {
        if (player == null || sound == null) {
            return;
        }
        EventCore.playSound(player, sound, volume, pitch);
    }

    public void playSoundToParticipants(final Sound sound) {
        playSoundToParticipants(sound, 1.0f, 1.0f);
    }

    public void playSoundToParticipants(final Sound sound, final float volume, final float pitch) {
        EventCore.playSound(session.registry().onlineParticipants(), sound, volume, pitch);
    }

    public void playSoundToPlayers(final Collection<Player> players, final Sound sound,
                            final float volume, final float pitch) {
        if (players == null || sound == null) {
            return;
        }
        EventCore.playSound(players, sound, volume, pitch);
    }

    public void playSoundToAllOnline(final Sound sound) {
        if (sound == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            playSoundToPlayer(player, sound, 1.0f, 1.0f);
        }
    }

    public void broadcastKillFeed(final Player victim, final String victimName, final Player killer,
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

    public void broadcastPlayerEliminated(final String playerName, final PvPBattlegroundTeam team) {
        session.plugin().getMessages().broadcast("game.eliminated.player-broadcast", Map.of(
                "player", playerName,
                "team", team.getName()));
    }

    public void broadcastTeamEliminated(final PvPBattlegroundTeam team, final int teamsLeft) {
        session.plugin().getMessages().broadcast("game.eliminated.team-broadcast", Map.of(
                "team", team.getName(),
                "teams_left", String.valueOf(teamsLeft)));
    }
}
