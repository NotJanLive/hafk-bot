package de.notjan.bot.access;

import de.notjan.bot.access.DashboardAccess.Grant;
import de.notjan.bot.access.ModuleAccess.Level;
import de.notjan.bot.guild.GuildSettingsService;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.ISnowflake;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.requests.ErrorResponse;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public final class AccessService {

    private final GuildSettingsService settings;
    private final PermissionRepository permissions;

    public AccessService(GuildSettingsService settings, PermissionRepository permissions) {
        this.settings = settings;
        this.permissions = permissions;
    }

    public Optional<Grant> check(Guild guild, long userId) {
        return findMember(guild, userId).flatMap(member -> grant(guild, member));
    }

    public Map<String, Level> levels(Guild guild, long userId) {
        return findMember(guild, userId).map(member -> levels(guild, member)).orElseGet(() -> ModuleAccess.combine(Set.of(), Set.of(), Map.of()));
    }

    public Map<String, Level> levels(Guild guild, Member member) {
        Optional<Grant> grant = grant(guild, member);
        if (grant.isEmpty()) {
            return ModuleAccess.combine(Set.of(), Set.of(), Map.of());
        }
        if (grant.get() != Grant.DASHBOARD_ROLE) {
            return ModuleAccess.full();
        }
        return ModuleAccess.combine(member.getRoles().stream().map(ISnowflake::getIdLong).toList(),
                settings.get(guild.getIdLong()).dashboardRoleIds(), permissions.load(guild.getIdLong()));
    }

    public Level level(Guild guild, long userId, String module) {
        return levels(guild, userId).getOrDefault(module, Level.NONE);
    }

    public boolean can(Guild guild, long userId, String module, Level required) {
        return level(guild, userId, module).allows(required);
    }

    public void require(Guild guild, long userId, String module, Level required) {
        if (!can(guild, userId, module, required)) {
            throw new UserFacingException(required == Level.EDIT
                    ? "Dafür brauchst du im Dashboard das Recht, dieses Modul zu bearbeiten."
                    : "Dafür brauchst du im Dashboard Zugriff auf dieses Modul.");
        }
    }

    public Map<Long, Map<String, Level>> configured(Guild guild) {
        return permissions.load(guild.getIdLong());
    }

    public void saveConfigured(Guild guild, Map<Long, Map<String, Level>> configured) {
        permissions.save(guild.getIdLong(), configured);
    }

    public Set<Long> dashboardRoleIds(Guild guild) {
        return settings.get(guild.getIdLong()).dashboardRoleIds();
    }

    public Set<Long> dashboardRoleIds(Guild guild, String module, Level required) {
        Map<Long, Map<String, Level>> configured = permissions.load(guild.getIdLong());
        return dashboardRoleIds(guild).stream()
                .filter(roleId -> configured.getOrDefault(roleId, Map.of()).getOrDefault(module, Level.EDIT).allows(required))
                .collect(Collectors.toSet());
    }

    private Optional<Grant> grant(Guild guild, Member member) {
        return DashboardAccess.evaluate(
                member.isOwner(),
                member.getPermissions(),
                member.getRoles().stream().map(ISnowflake::getIdLong).toList(),
                settings.get(guild.getIdLong()).dashboardRoleIds());
    }

    private static Optional<Member> findMember(Guild guild, long userId) {
        Member cached = guild.getMemberById(userId);
        if (cached != null) {
            return Optional.of(cached);
        }
        try {
            return Optional.of(guild.retrieveMemberById(userId).complete());
        } catch (ErrorResponseException e) {
            if (e.getErrorResponse() == ErrorResponse.UNKNOWN_MEMBER || e.getErrorResponse() == ErrorResponse.UNKNOWN_USER) {
                return Optional.empty();
            }
            throw e;
        }
    }
}
