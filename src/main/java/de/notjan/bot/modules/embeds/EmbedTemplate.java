package de.notjan.bot.modules.embeds;

import de.notjan.bot.message.MessagePayload;

import java.time.Instant;

public record EmbedTemplate(long id, long guildId, String name, MessagePayload payload, boolean shared, long createdBy, Instant createdAt,
                            Instant updatedAt) {

    public boolean visibleTo(long userId) {
        return shared || createdBy == userId;
    }
}
