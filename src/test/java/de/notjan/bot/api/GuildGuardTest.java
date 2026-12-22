package de.notjan.bot.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuildGuardTest {

    @Test
    void extractsSectionAfterGuildId() {
        assertEquals("tickets", GuildGuard.section("/api/v1/guilds/123/tickets/5/close", "123"));
        assertEquals("audit-log", GuildGuard.section("/api/v1/guilds/123/audit-log", "123"));
        assertEquals("", GuildGuard.section("/api/v1/guilds/123", "123"));
    }
}
