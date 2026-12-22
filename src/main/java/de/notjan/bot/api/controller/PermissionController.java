package de.notjan.bot.api.controller;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.ModuleAccess;
import de.notjan.bot.access.ModuleAccess.Level;
import de.notjan.bot.api.ApiController;
import de.notjan.bot.api.ApiException;
import de.notjan.bot.api.GuildGuard;
import de.notjan.bot.api.GuildGuard.GuildRequest;
import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.audit.AuditLogService;
import io.javalin.http.Context;
import net.dv8tion.jda.api.entities.Guild;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.javalin.apibuilder.ApiBuilder.get;
import static io.javalin.apibuilder.ApiBuilder.put;

public final class PermissionController implements ApiController {

    record RolePermissionsDto(String roleId, Map<String, Level> modules) {
    }

    record PermissionsDto(List<String> modules, List<RolePermissionsDto> roles) {
    }

    record PermissionsRequest(List<RolePermissionsDto> roles) {
    }

    private final GuildGuard guard;
    private final AccessService access;
    private final AuditLogService audit;

    public PermissionController(GuildGuard guard, AccessService access, AuditLogService audit) {
        this.guard = guard;
        this.access = access;
        this.audit = audit;
    }

    @Override
    public void addEndpoints() {
        get("/guilds/{guildId}/permissions", this::show);
        put("/guilds/{guildId}/permissions", this::update);
    }

    private void show(Context ctx) {
        GuildRequest request = guard.require(ctx);
        ctx.json(dto(request.guild()));
    }

    private void update(Context ctx) {
        GuildRequest request = guard.requireAdmin(ctx);
        Guild guild = request.guild();
        PermissionsRequest body = ApiController.readBody(ctx, PermissionsRequest.class);
        Set<Long> dashboardRoles = access.dashboardRoleIds(guild);
        Map<Long, Map<String, Level>> configured = new HashMap<>();
        List<String> lines = new ArrayList<>();
        for (RolePermissionsDto role : body.roles() == null ? List.<RolePermissionsDto>of() : body.roles()) {
            long roleId = GuildGuard.snowflake(role.roleId(), "roleId");
            if (!dashboardRoles.contains(roleId)) {
                throw ApiException.badRequest("Die Rolle " + roleId + " ist keine Dashboard-Rolle.");
            }
            Map<String, Level> modules = new LinkedHashMap<>();
            for (String module : ModuleAccess.MODULES) {
                Level level = role.modules() == null ? null : role.modules().get(module);
                modules.put(module, level == null ? Level.EDIT : level);
            }
            configured.put(roleId, modules);
            List<String> restricted = modules.entrySet().stream()
                    .filter(entry -> entry.getValue() != Level.EDIT)
                    .map(entry -> entry.getKey() + " " + (entry.getValue() == Level.VIEW ? "nur lesen" : "kein Zugriff"))
                    .toList();
            lines.add("<@&" + roleId + ">: " + (restricted.isEmpty() ? "voller Zugriff" : String.join(", ", restricted)));
        }
        access.saveConfigured(guild, configured);
        if (!lines.isEmpty()) {
            audit.record(guild, request.userId(), Source.DASHBOARD, "settings.permissions", "Dashboard-Rechte geändert\n" + String.join("\n", lines),
                    Map.of());
        }
        ctx.json(dto(guild));
    }

    private PermissionsDto dto(Guild guild) {
        Map<Long, Map<String, Level>> configured = access.configured(guild);
        List<RolePermissionsDto> roles = access.dashboardRoleIds(guild).stream().sorted().map(roleId -> {
            Map<String, Level> modules = new LinkedHashMap<>();
            Map<String, Level> stored = configured.getOrDefault(roleId, Map.of());
            ModuleAccess.MODULES.forEach(module -> modules.put(module, stored.getOrDefault(module, Level.EDIT)));
            return new RolePermissionsDto(String.valueOf(roleId), modules);
        }).toList();
        return new PermissionsDto(ModuleAccess.MODULES, roles);
    }
}
