package de.notjan.bot.api.dto;

import de.notjan.bot.audit.AuditEntry;

import java.time.Instant;
import java.util.Map;

public record AuditEntryDto(
        String id,
        String userId,
        String userName,
        String userAvatarUrl,
        String source,
        String action,
        String summary,
        Map<String, UserRef> users,
        Instant createdAt
) {

    public record UserRef(String name, String avatarUrl) {
    }

    public static AuditEntryDto of(AuditEntry entry, UserRef actor, Map<String, UserRef> users) {
        return new AuditEntryDto(
                String.valueOf(entry.id()),
                String.valueOf(entry.userId()),
                actor == null ? null : actor.name(),
                actor == null ? null : actor.avatarUrl(),
                entry.source().name(),
                entry.action(),
                entry.summary(),
                users,
                entry.createdAt());
    }
}
