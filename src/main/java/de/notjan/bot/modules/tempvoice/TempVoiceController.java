package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.api.ApiController;
import de.notjan.bot.api.GuildGuard;
import de.notjan.bot.api.GuildGuard.GuildRequest;
import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.modules.tempvoice.TempVoice.Channel;
import de.notjan.bot.modules.tempvoice.TempVoice.Hub;
import de.notjan.bot.modules.tempvoice.TempVoice.HubDraft;
import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import io.javalin.http.Context;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import static io.javalin.apibuilder.ApiBuilder.delete;
import static io.javalin.apibuilder.ApiBuilder.get;
import static io.javalin.apibuilder.ApiBuilder.post;
import static io.javalin.apibuilder.ApiBuilder.put;

final class TempVoiceController implements ApiController {

    record HubDto(String id, String channelId, String channelName, String categoryId, String namePattern, int userLimit, Privacy privacy,
                  Integer bitrate, boolean remember, boolean panel) {

        static HubDto of(Guild guild, Hub hub) {
            VoiceChannel channel = guild.getVoiceChannelById(hub.channelId());
            return new HubDto(String.valueOf(hub.id()), String.valueOf(hub.channelId()), channel == null ? null : channel.getName(),
                    hub.categoryId() == null ? null : String.valueOf(hub.categoryId()), hub.namePattern(), hub.userLimit(), hub.privacy(),
                    hub.bitrate(), hub.remember(), hub.panel());
        }
    }

    record ChannelDto(String channelId, String name, String hubId, String ownerId, String ownerName, String ownerAvatarUrl, int memberCount,
                      int userLimit, Privacy privacy, Instant createdAt) {

        static ChannelDto of(Guild guild, Channel row) {
            VoiceChannel channel = guild.getVoiceChannelById(row.channelId());
            if (channel == null) {
                return null;
            }
            Member owner = guild.getMemberById(row.ownerId());
            return new ChannelDto(String.valueOf(row.channelId()), channel.getName(), row.hubId() == null ? null : String.valueOf(row.hubId()),
                    String.valueOf(row.ownerId()), owner == null ? null : owner.getEffectiveName(),
                    owner == null ? null : owner.getEffectiveAvatarUrl(), channel.getMembers().size(), channel.getUserLimit(), row.privacy(),
                    row.createdAt());
        }
    }

    record OverviewDto(int maxHubs, int maxBitrate, List<String> missingPermissions, List<HubDto> hubs, List<ChannelDto> channels) {
    }

    record HubRequest(String channelId, String categoryId, String namePattern, int userLimit, Privacy privacy, Integer bitrate,
                      boolean remember, boolean panel) {

        HubDraft toDraft() {
            return new HubDraft(snowflake(channelId, "channelId"), snowflake(categoryId, "categoryId"), namePattern, userLimit, privacy,
                    bitrate, remember, panel);
        }
    }

    private final GuildGuard guard;
    private final TempVoiceService service;

    TempVoiceController(GuildGuard guard, TempVoiceService service) {
        this.guard = guard;
        this.service = service;
    }

    @Override
    public void addEndpoints() {
        get("/guilds/{guildId}/temp-voice", this::overview);
        post("/guilds/{guildId}/temp-voice/hubs", this::create);
        put("/guilds/{guildId}/temp-voice/hubs/{hubId}", this::update);
        delete("/guilds/{guildId}/temp-voice/hubs/{hubId}", this::remove);
        delete("/guilds/{guildId}/temp-voice/channels/{channelId}", this::removeChannel);
    }

    private void overview(Context ctx) {
        Guild guild = guard.require(ctx).guild();
        ctx.json(new OverviewDto(TempVoiceService.MAX_HUBS, TempVoiceService.maxBitrate(guild),
                TempVoicePermissions.missing(guild.getSelfMember()),
                service.hubs(guild.getIdLong()).stream().map(hub -> HubDto.of(guild, hub)).toList(),
                service.channels(guild.getIdLong()).stream().map(row -> ChannelDto.of(guild, row)).filter(Objects::nonNull).toList()));
    }

    private void create(Context ctx) {
        GuildRequest request = guard.require(ctx);
        HubRequest body = ApiController.readBody(ctx, HubRequest.class);
        ctx.status(201).json(HubDto.of(request.guild(), service.createHub(request.guild(), request.userId(), Source.DASHBOARD, body.toDraft())));
    }

    private void update(Context ctx) {
        GuildRequest request = guard.require(ctx);
        HubRequest body = ApiController.readBody(ctx, HubRequest.class);
        ctx.json(HubDto.of(request.guild(), service.updateHub(request.guild(), request.userId(), Source.DASHBOARD,
                ApiController.longParam(ctx, "hubId"), body.toDraft())));
    }

    private void remove(Context ctx) {
        GuildRequest request = guard.require(ctx);
        service.deleteHub(request.guild(), request.userId(), Source.DASHBOARD, ApiController.longParam(ctx, "hubId"),
                Boolean.parseBoolean(ctx.queryParam("deleteChannel")));
        ctx.status(204);
    }

    private void removeChannel(Context ctx) {
        GuildRequest request = guard.require(ctx);
        Channel row = service.require(request.guild(), ApiController.longParam(ctx, "channelId"));
        service.delete(request.guild(), request.userId(), Source.DASHBOARD, row);
        ctx.status(204);
    }

    private static Long snowflake(String value, String field) {
        return value == null || value.isBlank() ? null : GuildGuard.snowflake(value, field);
    }
}
