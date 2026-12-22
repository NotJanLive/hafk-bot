package de.notjan.bot.modules.welcome;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.notjan.bot.message.MessagePayload;
import org.jdbi.v3.core.Jdbi;

import java.util.HashSet;
import java.util.Set;

public final class WelcomeRepository {

    private final Jdbi jdbi;
    private final ObjectMapper json;

    public WelcomeRepository(Jdbi jdbi, ObjectMapper json) {
        this.jdbi = jdbi;
        this.json = json;
    }

    WelcomeSettings find(long guildId) {
        return jdbi.withHandle(handle -> {
            Set<Long> roles = new HashSet<>(handle.createQuery("SELECT role_id FROM welcome_roles WHERE guild_id = :guildId")
                    .bind("guildId", guildId)
                    .mapTo(Long.class)
                    .list());
            return handle.createQuery("SELECT * FROM welcome_settings WHERE guild_id = :guildId")
                    .bind("guildId", guildId)
                    .map((rs, ctx) -> new WelcomeSettings(guildId,
                            rs.getBoolean("enabled"),
                            rs.getObject("channel_id", Long.class),
                            read(rs.getString("payload")),
                            rs.getBoolean("dm_enabled"),
                            read(rs.getString("dm_payload")),
                            rs.getBoolean("leave_enabled"),
                            rs.getObject("leave_channel_id", Long.class),
                            read(rs.getString("leave_payload")),
                            rs.getBoolean("ignore_bots"),
                            roles))
                    .findOne()
                    .orElseGet(() -> {
                        WelcomeSettings defaults = WelcomeSettings.defaults(guildId);
                        return new WelcomeSettings(guildId, defaults.enabled(), null, null, false, null, false, null, null,
                                defaults.ignoreBots(), roles);
                    });
        });
    }

    void save(WelcomeSettings settings) {
        jdbi.useTransaction(handle -> {
            handle.createUpdate("""
                            INSERT INTO welcome_settings (guild_id, enabled, channel_id, payload, dm_enabled, dm_payload, leave_enabled,
                                                          leave_channel_id, leave_payload, ignore_bots)
                            VALUES (:guildId, :enabled, :channelId, :payload, :dmEnabled, :dmPayload, :leaveEnabled, :leaveChannelId,
                                    :leavePayload, :ignoreBots)
                            ON DUPLICATE KEY UPDATE enabled = VALUES(enabled), channel_id = VALUES(channel_id), payload = VALUES(payload),
                                dm_enabled = VALUES(dm_enabled), dm_payload = VALUES(dm_payload), leave_enabled = VALUES(leave_enabled),
                                leave_channel_id = VALUES(leave_channel_id), leave_payload = VALUES(leave_payload),
                                ignore_bots = VALUES(ignore_bots)""")
                    .bind("guildId", settings.guildId())
                    .bind("enabled", settings.enabled())
                    .bind("channelId", settings.channelId())
                    .bind("payload", write(settings.payload()))
                    .bind("dmEnabled", settings.dmEnabled())
                    .bind("dmPayload", write(settings.dmPayload()))
                    .bind("leaveEnabled", settings.leaveEnabled())
                    .bind("leaveChannelId", settings.leaveChannelId())
                    .bind("leavePayload", write(settings.leavePayload()))
                    .bind("ignoreBots", settings.ignoreBots())
                    .execute();
            handle.createUpdate("DELETE FROM welcome_roles WHERE guild_id = :guildId").bind("guildId", settings.guildId()).execute();
            if (!settings.roleIds().isEmpty()) {
                var batch = handle.prepareBatch("INSERT INTO welcome_roles (guild_id, role_id) VALUES (:guildId, :roleId)");
                settings.roleIds().forEach(roleId -> batch.bind("guildId", settings.guildId()).bind("roleId", roleId).add());
                batch.execute();
            }
        });
    }

    long count(long guildId) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT COUNT(*) FROM welcome_settings WHERE guild_id = :guildId")
                .bind("guildId", guildId)
                .mapTo(Long.class)
                .one());
    }

    void delete(long guildId) {
        jdbi.useTransaction(handle -> {
            handle.createUpdate("DELETE FROM welcome_settings WHERE guild_id = :guildId").bind("guildId", guildId).execute();
            handle.createUpdate("DELETE FROM welcome_roles WHERE guild_id = :guildId").bind("guildId", guildId).execute();
        });
    }

    private String write(MessagePayload payload) {
        if (payload == null) {
            return null;
        }
        try {
            return json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Payload is not serializable", e);
        }
    }

    private MessagePayload read(String value) {
        if (value == null) {
            return null;
        }
        try {
            return json.readValue(value, MessagePayload.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored payload is not valid JSON", e);
        }
    }
}
