package de.notjan.bot.modules.welcome;

import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.api.ApiController;
import de.notjan.bot.api.GuildGuard;
import de.notjan.bot.api.GuildGuard.GuildRequest;
import de.notjan.bot.message.MessagePayload;
import de.notjan.bot.util.UserFacingException;
import io.javalin.http.Context;
import net.dv8tion.jda.api.entities.Member;

import java.util.List;
import java.util.stream.Collectors;

import static io.javalin.apibuilder.ApiBuilder.get;
import static io.javalin.apibuilder.ApiBuilder.post;
import static io.javalin.apibuilder.ApiBuilder.put;

final class WelcomeController implements ApiController {

    record WelcomeDto(boolean enabled, String channelId, MessagePayload payload, boolean dmEnabled, MessagePayload dmPayload,
                      boolean leaveEnabled, String leaveChannelId, MessagePayload leavePayload, boolean ignoreBots, List<String> roleIds) {

        static WelcomeDto of(WelcomeSettings settings) {
            return new WelcomeDto(settings.enabled(), id(settings.channelId()), settings.payload(), settings.dmEnabled(), settings.dmPayload(),
                    settings.leaveEnabled(), id(settings.leaveChannelId()), settings.leavePayload(), settings.ignoreBots(),
                    settings.roleIds().stream().sorted().map(String::valueOf).toList());
        }

        WelcomeSettings toSettings(long guildId) {
            return new WelcomeSettings(guildId, enabled, snowflake(channelId, "channelId"), empty(payload), dmEnabled, empty(dmPayload),
                    leaveEnabled, snowflake(leaveChannelId, "leaveChannelId"), empty(leavePayload), ignoreBots,
                    roleIds == null ? null : roleIds.stream().map(id -> GuildGuard.snowflake(id, "roleIds")).collect(Collectors.toSet()));
        }
    }

    record TestRequest(String kind, WelcomeDto settings) {
    }

    private final GuildGuard guard;
    private final WelcomeService service;

    WelcomeController(GuildGuard guard, WelcomeService service) {
        this.guard = guard;
        this.service = service;
    }

    @Override
    public void addEndpoints() {
        get("/guilds/{guildId}/welcome", this::show);
        put("/guilds/{guildId}/welcome", this::update);
        post("/guilds/{guildId}/welcome/test", this::test);
    }

    private void show(Context ctx) {
        GuildRequest request = guard.require(ctx);
        ctx.json(WelcomeDto.of(service.settings(request.guild().getIdLong())));
    }

    private void update(Context ctx) {
        GuildRequest request = guard.require(ctx);
        WelcomeDto body = ApiController.readBody(ctx, WelcomeDto.class);
        ctx.json(WelcomeDto.of(service.save(request.guild(), request.userId(), Source.DASHBOARD, body.toSettings(request.guild().getIdLong()))));
    }

    private void test(Context ctx) {
        GuildRequest request = guard.require(ctx);
        TestRequest body = ApiController.readBody(ctx, TestRequest.class);
        if (body.settings() == null) {
            throw new UserFacingException("Es fehlen die Einstellungen für den Test.");
        }
        Member member = request.guild().retrieveMemberById(request.userId()).complete();
        service.sendTest(request.guild(), member, body.settings().toSettings(request.guild().getIdLong()), body.kind() == null ? "" : body.kind());
        ctx.status(204);
    }

    private static MessagePayload empty(MessagePayload payload) {
        if (payload == null) {
            return null;
        }
        boolean blank = (payload.content() == null || payload.content().isBlank()) && payload.embeds().isEmpty();
        return blank ? null : payload;
    }

    private static Long snowflake(String value, String field) {
        return value == null || value.isBlank() ? null : GuildGuard.snowflake(value, field);
    }

    private static String id(Long value) {
        return value == null ? null : String.valueOf(value);
    }
}
