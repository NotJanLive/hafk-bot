package de.notjan.bot.modules.welcome;

import de.notjan.bot.message.MessagePayload;
import de.notjan.bot.message.MessagePayload.Embed;
import de.notjan.bot.message.MessagePayload.Media;

import java.util.List;
import java.util.Set;

public record WelcomeSettings(long guildId, boolean enabled, Long channelId, MessagePayload payload, boolean dmEnabled,
                              MessagePayload dmPayload, boolean leaveEnabled, Long leaveChannelId, MessagePayload leavePayload,
                              boolean ignoreBots, Set<Long> roleIds) {

    private static final MessagePayload DEFAULT_JOIN = new MessagePayload("{user}", List.of(new Embed("Willkommen auf {server}! 👋",
            "Schön, dass du da bist, {user.name}. Du bist unser {membercount}. Mitglied.", null, 0x5B6CFF, null, null, null,
            new Media("{user.avatar}"), null, List.of())));
    private static final MessagePayload DEFAULT_DM = new MessagePayload(null, List.of(new Embed("Willkommen auf {server}!",
            "Hi {user.name}, schau dir am besten zuerst die Regeln an. Viel Spaß!", null, 0x5B6CFF, null, null, null, null, null, List.of())));
    private static final MessagePayload DEFAULT_LEAVE = new MessagePayload(null, List.of(new Embed(null,
            "**{user.name}** hat den Server verlassen. Wir sind jetzt {membercount}.", null, 0x4E5058, null, null, null, null, null, List.of())));

    public WelcomeSettings {
        roleIds = roleIds == null ? Set.of() : Set.copyOf(roleIds);
    }

    WelcomeSettings withDefaultMessages() {
        return new WelcomeSettings(guildId, enabled, channelId, payload == null ? DEFAULT_JOIN : payload, dmEnabled,
                dmPayload == null ? DEFAULT_DM : dmPayload, leaveEnabled, leaveChannelId, leavePayload == null ? DEFAULT_LEAVE : leavePayload,
                ignoreBots, roleIds);
    }

    WelcomeSettings withJoin(boolean active, Long channel) {
        return new WelcomeSettings(guildId, active, channel, payload, dmEnabled, dmPayload, leaveEnabled, leaveChannelId, leavePayload,
                ignoreBots, roleIds);
    }

    WelcomeSettings withDm(boolean active) {
        return new WelcomeSettings(guildId, enabled, channelId, payload, active, dmPayload, leaveEnabled, leaveChannelId, leavePayload,
                ignoreBots, roleIds);
    }

    WelcomeSettings withLeave(boolean active, Long channel) {
        return new WelcomeSettings(guildId, enabled, channelId, payload, dmEnabled, dmPayload, active, channel, leavePayload, ignoreBots,
                roleIds);
    }

    static WelcomeSettings defaults(long guildId) {
        return new WelcomeSettings(guildId, false, null, null, false, null, false, null, null, true, Set.of());
    }
}
