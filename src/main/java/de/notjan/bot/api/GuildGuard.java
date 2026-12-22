package de.notjan.bot.api;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.DashboardAccess.Grant;
import de.notjan.bot.access.ModuleAccess;
import de.notjan.bot.access.ModuleAccess.Level;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;

import java.util.Map;

public final class GuildGuard {

    public static final String ACTING_USER_HEADER = "X-Acting-User";

    private final JDA jda;
    private final AccessService access;

    public GuildGuard(JDA jda, AccessService access) {
        this.jda = jda;
        this.access = access;
    }

    public GuildRequest require(Context ctx) {
        long guildId = snowflake(ctx.pathParam("guildId"), "guildId");
        long userId = actingUser(ctx);

        Guild guild = jda.getGuildById(guildId);
        if (guild == null) {
            throw ApiException.notFound("Der Bot ist nicht auf diesem Server.");
        }
        Grant grant = access.check(guild, userId)
                .orElseThrow(() -> ApiException.forbidden("Kein Zugriff auf diesen Server."));
        Map<String, Level> levels = grant == Grant.DASHBOARD_ROLE ? access.levels(guild, userId) : ModuleAccess.full();
        GuildRequest request = new GuildRequest(guild, userId, grant, levels);
        authorize(ctx, request);
        return request;
    }

    public GuildRequest requireAdmin(Context ctx) {
        GuildRequest request = require(ctx);
        if (request.grant() == Grant.DASHBOARD_ROLE) {
            throw ApiException.forbidden("Nur Admins und Mitglieder mit „Server verwalten“ dürfen das.");
        }
        return request;
    }

    static String section(String path, String guildId) {
        String marker = "/guilds/" + guildId;
        int index = path.indexOf(marker);
        if (index < 0) {
            return "";
        }
        String rest = path.substring(index + marker.length());
        if (rest.startsWith("/")) {
            rest = rest.substring(1);
        }
        int slash = rest.indexOf('/');
        return slash < 0 ? rest : rest.substring(0, slash);
    }

    private static void authorize(Context ctx, GuildRequest request) {
        if (request.grant() != Grant.DASHBOARD_ROLE) {
            return;
        }
        boolean write = ctx.method() != HandlerType.GET && ctx.method() != HandlerType.HEAD;
        String section = section(ctx.path(), ctx.pathParam("guildId"));
        if (ModuleAccess.isModule(section)) {
            Level level = request.level(section);
            if (level == Level.NONE) {
                throw ApiException.forbidden("Du hast keinen Zugriff auf dieses Modul.");
            }
            if (write && level != Level.EDIT) {
                throw ApiException.forbidden("Du darfst dieses Modul nur ansehen, nicht ändern.");
            }
            return;
        }
        if (!write) {
            return;
        }
        switch (section) {
            case "settings", "permissions" -> throw ApiException.forbidden("Nur Admins und Mitglieder mit „Server verwalten“ dürfen das.");
            case "channels" -> {
                if (request.levels().values().stream().noneMatch(level -> level == Level.EDIT)) {
                    throw ApiException.forbidden("Du darfst keine Kanäle anlegen.");
                }
            }
            default -> {
            }
        }
    }

    public static long actingUser(Context ctx) {
        String header = ctx.header(ACTING_USER_HEADER);
        if (header == null) {
            throw ApiException.badRequest("Header " + ACTING_USER_HEADER + " fehlt.");
        }
        return snowflake(header, ACTING_USER_HEADER);
    }

    public static long snowflake(String value, String name) {
        try {
            long id = Long.parseUnsignedLong(value);
            if (id <= 0) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException e) {
            throw ApiException.badRequest(name + " ist keine gültige Discord-ID.");
        }
    }

    public record GuildRequest(Guild guild, long userId, Grant grant, Map<String, Level> levels) {

        public Level level(String module) {
            return levels.getOrDefault(module, Level.NONE);
        }
    }
}
