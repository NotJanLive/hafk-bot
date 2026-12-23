package de.notjan.bot.modules.tempvoice;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.notjan.bot.modules.tempvoice.TempVoice.Channel;
import de.notjan.bot.modules.tempvoice.TempVoice.Hub;
import de.notjan.bot.modules.tempvoice.TempVoice.HubDraft;
import de.notjan.bot.modules.tempvoice.TempVoice.Mute;
import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import de.notjan.bot.modules.tempvoice.TempVoice.Profile;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.mapper.RowMapper;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class TempVoiceRepository {

    private static final TypeReference<Set<Long>> IDS = new TypeReference<>() {
    };
    private static final RowMapper<Hub> HUB = (rs, ctx) -> new Hub(
            rs.getLong("id"),
            rs.getLong("guild_id"),
            rs.getLong("channel_id"),
            rs.getObject("category_id", Long.class),
            rs.getString("name_pattern"),
            rs.getInt("user_limit"),
            Privacy.valueOf(rs.getString("privacy")),
            rs.getObject("bitrate", Integer.class),
            rs.getBoolean("remember"),
            rs.getBoolean("panel"));

    private static final RowMapper<Mute> MUTE = (rs, ctx) -> new Mute(rs.getLong("guild_id"), rs.getLong("user_id"), rs.getLong("channel_id"));

    private final Jdbi jdbi;
    private final ObjectMapper json;
    private final RowMapper<Channel> channelMapper;

    public TempVoiceRepository(Jdbi jdbi, ObjectMapper json) {
        this.jdbi = jdbi;
        this.json = json;
        this.channelMapper = (rs, ctx) -> new Channel(
                rs.getLong("channel_id"),
                rs.getLong("guild_id"),
                rs.getObject("hub_id", Long.class),
                rs.getLong("owner_id"),
                rs.getInt("number"),
                Privacy.valueOf(rs.getString("privacy")),
                read(rs.getString("trusted")),
                read(rs.getString("blocked")),
                rs.getObject("panel_message_id", Long.class),
                rs.getTimestamp("created_at").toInstant());
    }

    List<Hub> hubs(long guildId) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_hubs WHERE guild_id = :guildId ORDER BY id")
                .bind("guildId", guildId)
                .map(HUB)
                .list());
    }

    List<Hub> allHubs() {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_hubs").map(HUB).list());
    }

    Optional<Hub> hub(long id) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_hubs WHERE id = :id")
                .bind("id", id)
                .map(HUB)
                .findOne());
    }

    Optional<Hub> hubByChannel(long channelId) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_hubs WHERE channel_id = :channelId")
                .bind("channelId", channelId)
                .map(HUB)
                .findOne());
    }

    long insertHub(long guildId, HubDraft draft) {
        return jdbi.withHandle(handle -> handle.createUpdate("""
                        INSERT INTO temp_voice_hubs (guild_id, channel_id, category_id, name_pattern, user_limit, privacy, bitrate, remember, panel)
                        VALUES (:guildId, :channelId, :categoryId, :namePattern, :userLimit, :privacy, :bitrate, :remember, :panel)""")
                .bind("guildId", guildId)
                .bind("channelId", draft.channelId())
                .bind("categoryId", draft.categoryId())
                .bind("namePattern", draft.namePattern())
                .bind("userLimit", draft.userLimit())
                .bind("privacy", draft.privacy().name())
                .bind("bitrate", draft.bitrate())
                .bind("remember", draft.remember())
                .bind("panel", draft.panel())
                .executeAndReturnGeneratedKeys("id")
                .mapTo(Long.class)
                .one());
    }

    void updateHub(long id, HubDraft draft) {
        jdbi.useHandle(handle -> handle.createUpdate("""
                        UPDATE temp_voice_hubs SET channel_id = :channelId, category_id = :categoryId, name_pattern = :namePattern,
                            user_limit = :userLimit, privacy = :privacy, bitrate = :bitrate, remember = :remember, panel = :panel
                        WHERE id = :id""")
                .bind("id", id)
                .bind("channelId", draft.channelId())
                .bind("categoryId", draft.categoryId())
                .bind("namePattern", draft.namePattern())
                .bind("userLimit", draft.userLimit())
                .bind("privacy", draft.privacy().name())
                .bind("bitrate", draft.bitrate())
                .bind("remember", draft.remember())
                .bind("panel", draft.panel())
                .execute());
    }

    void deleteHub(long id) {
        jdbi.useHandle(handle -> handle.createUpdate("DELETE FROM temp_voice_hubs WHERE id = :id").bind("id", id).execute());
    }

    long countHubs(long guildId) {
        return count("SELECT COUNT(*) FROM temp_voice_hubs WHERE guild_id = :guildId", guildId);
    }

    void deleteHubs(long guildId) {
        jdbi.useHandle(handle -> handle.createUpdate("DELETE FROM temp_voice_hubs WHERE guild_id = :guildId")
                .bind("guildId", guildId)
                .execute());
    }

    List<Channel> channels(long guildId) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_channels WHERE guild_id = :guildId ORDER BY created_at")
                .bind("guildId", guildId)
                .map(channelMapper)
                .list());
    }

    List<Channel> allChannels() {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_channels").map(channelMapper).list());
    }

    Optional<Channel> channel(long channelId) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_channels WHERE channel_id = :channelId")
                .bind("channelId", channelId)
                .map(channelMapper)
                .findOne());
    }

    void insertChannel(Channel channel) {
        jdbi.useHandle(handle -> handle.createUpdate("""
                        INSERT INTO temp_voice_channels (channel_id, guild_id, hub_id, owner_id, number, privacy, trusted, blocked)
                        VALUES (:channelId, :guildId, :hubId, :ownerId, :number, :privacy, :trusted, :blocked)""")
                .bind("channelId", channel.channelId())
                .bind("guildId", channel.guildId())
                .bind("hubId", channel.hubId())
                .bind("ownerId", channel.ownerId())
                .bind("number", channel.number())
                .bind("privacy", channel.privacy().name())
                .bind("trusted", write(channel.trusted()))
                .bind("blocked", write(channel.blocked()))
                .execute());
    }

    void updateChannel(Channel channel) {
        jdbi.useHandle(handle -> handle.createUpdate("""
                        UPDATE temp_voice_channels SET owner_id = :ownerId, privacy = :privacy, trusted = :trusted, blocked = :blocked
                        WHERE channel_id = :channelId""")
                .bind("channelId", channel.channelId())
                .bind("ownerId", channel.ownerId())
                .bind("privacy", channel.privacy().name())
                .bind("trusted", write(channel.trusted()))
                .bind("blocked", write(channel.blocked()))
                .execute());
    }

    void setPanelMessage(long channelId, long messageId) {
        jdbi.useHandle(handle -> handle.createUpdate("UPDATE temp_voice_channels SET panel_message_id = :messageId WHERE channel_id = :channelId")
                .bind("channelId", channelId)
                .bind("messageId", messageId)
                .execute());
    }

    void deleteChannel(long channelId) {
        jdbi.useHandle(handle -> handle.createUpdate("DELETE FROM temp_voice_channels WHERE channel_id = :channelId")
                .bind("channelId", channelId)
                .execute());
    }

    List<Mute> allMutes() {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_mutes").map(MUTE).list());
    }

    Optional<Mute> mute(long guildId, long userId) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_mutes WHERE guild_id = :guildId AND user_id = :userId")
                .bind("guildId", guildId)
                .bind("userId", userId)
                .map(MUTE)
                .findOne());
    }

    void saveMute(Mute mute) {
        jdbi.useHandle(handle -> handle.createUpdate("""
                        INSERT INTO temp_voice_mutes (guild_id, user_id, channel_id) VALUES (:guildId, :userId, :channelId)
                        ON DUPLICATE KEY UPDATE channel_id = VALUES(channel_id)""")
                .bind("guildId", mute.guildId())
                .bind("userId", mute.userId())
                .bind("channelId", mute.channelId())
                .execute());
    }

    void deleteMute(long guildId, long userId) {
        jdbi.useHandle(handle -> handle.createUpdate("DELETE FROM temp_voice_mutes WHERE guild_id = :guildId AND user_id = :userId")
                .bind("guildId", guildId)
                .bind("userId", userId)
                .execute());
    }

    Profile profile(long guildId, long userId) {
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM temp_voice_profiles WHERE guild_id = :guildId AND user_id = :userId")
                .bind("guildId", guildId)
                .bind("userId", userId)
                .map((rs, ctx) -> new Profile(guildId, userId,
                        rs.getString("name"),
                        rs.getObject("user_limit", Integer.class),
                        rs.getString("privacy") == null ? null : Privacy.valueOf(rs.getString("privacy")),
                        read(rs.getString("trusted")),
                        read(rs.getString("blocked"))))
                .findOne()
                .orElseGet(() -> Profile.empty(guildId, userId)));
    }

    void saveProfile(Profile profile) {
        jdbi.useHandle(handle -> handle.createUpdate("""
                        INSERT INTO temp_voice_profiles (guild_id, user_id, name, user_limit, privacy, trusted, blocked)
                        VALUES (:guildId, :userId, :name, :userLimit, :privacy, :trusted, :blocked)
                        ON DUPLICATE KEY UPDATE name = VALUES(name), user_limit = VALUES(user_limit), privacy = VALUES(privacy),
                            trusted = VALUES(trusted), blocked = VALUES(blocked)""")
                .bind("guildId", profile.guildId())
                .bind("userId", profile.userId())
                .bind("name", profile.name())
                .bind("userLimit", profile.userLimit())
                .bind("privacy", profile.privacy() == null ? null : profile.privacy().name())
                .bind("trusted", write(profile.trusted()))
                .bind("blocked", write(profile.blocked()))
                .execute());
    }

    long countProfiles(long guildId) {
        return count("SELECT COUNT(*) FROM temp_voice_profiles WHERE guild_id = :guildId", guildId);
    }

    void deleteProfiles(long guildId) {
        jdbi.useHandle(handle -> handle.createUpdate("DELETE FROM temp_voice_profiles WHERE guild_id = :guildId")
                .bind("guildId", guildId)
                .execute());
    }

    private long count(String sql, long guildId) {
        return jdbi.withHandle(handle -> handle.createQuery(sql).bind("guildId", guildId).mapTo(Long.class).one());
    }

    private String write(Set<Long> ids) {
        try {
            return json.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Ids are not serializable", e);
        }
    }

    private Set<Long> read(String value) {
        try {
            return json.readValue(value, IDS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored ids are not valid JSON", e);
        }
    }
}
