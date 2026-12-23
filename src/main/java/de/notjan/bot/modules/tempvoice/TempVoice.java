package de.notjan.bot.modules.tempvoice;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

final class TempVoice {

    enum Privacy {
        PUBLIC("Öffentlich", "Alle können beitreten", "🔊"),
        LOCKED("Gesperrt", "Alle sehen ihn, nur Eingeladene kommen rein", "🔒"),
        HIDDEN("Versteckt", "Nur Eingeladene sehen ihn und kommen rein", "👻");

        private final String label;
        private final String description;
        private final String emoji;

        Privacy(String label, String description, String emoji) {
            this.label = label;
            this.description = description;
            this.emoji = emoji;
        }

        String label() {
            return label;
        }

        String description() {
            return description;
        }

        String emoji() {
            return emoji;
        }
    }

    record HubDraft(Long channelId, Long categoryId, String namePattern, int userLimit, Privacy privacy, Integer bitrate,
                    boolean remember, boolean panel) {
    }

    record Hub(long id, long guildId, long channelId, Long categoryId, String namePattern, int userLimit, Privacy privacy,
               Integer bitrate, boolean remember, boolean panel) {
    }

    record Channel(long channelId, long guildId, Long hubId, long ownerId, int number, Privacy privacy, Set<Long> trusted,
                   Set<Long> blocked, Long panelMessageId, Instant createdAt) {

        Channel {
            trusted = Set.copyOf(trusted);
            blocked = Set.copyOf(blocked);
        }

        Channel withPrivacy(Privacy value) {
            return new Channel(channelId, guildId, hubId, ownerId, number, value, trusted, blocked, panelMessageId, createdAt);
        }

        Channel withPanelMessage(Long messageId) {
            return new Channel(channelId, guildId, hubId, ownerId, number, privacy, trusted, blocked, messageId, createdAt);
        }

        Channel withTrusted(Set<Long> ids) {
            return withAccess(plus(trusted, ids), minus(blocked, ids));
        }

        Channel withBlocked(Set<Long> ids) {
            return withAccess(minus(trusted, ids), plus(blocked, ids));
        }

        Channel withoutAccess(Set<Long> ids) {
            return withAccess(minus(trusted, ids), minus(blocked, ids));
        }

        Channel withOwner(long newOwnerId) {
            Set<Long> nextTrusted = minus(plus(trusted, Set.of(ownerId)), Set.of(newOwnerId));
            return new Channel(channelId, guildId, hubId, newOwnerId, number, privacy, nextTrusted, minus(blocked, Set.of(newOwnerId)),
                    panelMessageId, createdAt);
        }

        private Channel withAccess(Set<Long> nextTrusted, Set<Long> nextBlocked) {
            return new Channel(channelId, guildId, hubId, ownerId, number, privacy, nextTrusted, nextBlocked, panelMessageId, createdAt);
        }
    }

    record Mute(long guildId, long userId, long channelId) {
    }

    record Profile(long guildId, long userId, String name, Integer userLimit, Privacy privacy, Set<Long> trusted, Set<Long> blocked) {

        Profile {
            trusted = Set.copyOf(trusted);
            blocked = Set.copyOf(blocked);
        }

        static Profile empty(long guildId, long userId) {
            return new Profile(guildId, userId, null, null, null, Set.of(), Set.of());
        }

        Profile withName(String value) {
            return new Profile(guildId, userId, value, userLimit, privacy, trusted, blocked);
        }

        Profile withUserLimit(Integer value) {
            return new Profile(guildId, userId, name, value, privacy, trusted, blocked);
        }

        Profile withPrivacy(Privacy value) {
            return new Profile(guildId, userId, name, userLimit, value, trusted, blocked);
        }

        Profile withTrusted(Set<Long> ids) {
            return new Profile(guildId, userId, name, userLimit, privacy, plus(trusted, ids), minus(blocked, ids));
        }

        Profile withBlocked(Set<Long> ids) {
            return new Profile(guildId, userId, name, userLimit, privacy, minus(trusted, ids), plus(blocked, ids));
        }

        Profile withoutAccess(Set<Long> ids) {
            return new Profile(guildId, userId, name, userLimit, privacy, minus(trusted, ids), minus(blocked, ids));
        }
    }

    private TempVoice() {
    }

    private static Set<Long> plus(Set<Long> base, Set<Long> added) {
        Set<Long> result = new LinkedHashSet<>(base);
        result.addAll(added);
        return result;
    }

    private static Set<Long> minus(Set<Long> base, Set<Long> removed) {
        Set<Long> result = new LinkedHashSet<>(base);
        result.removeAll(removed);
        return result;
    }
}
