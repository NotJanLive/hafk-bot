package de.notjan.bot.access;

import de.notjan.bot.access.ModuleAccess.Level;
import org.jdbi.v3.core.Jdbi;

import java.util.HashMap;
import java.util.Map;

public final class PermissionRepository {

    private final Jdbi jdbi;

    public PermissionRepository(Jdbi jdbi) {
        this.jdbi = jdbi;
    }

    public Map<Long, Map<String, Level>> load(long guildId) {
        Map<Long, Map<String, Level>> result = new HashMap<>();
        jdbi.useHandle(handle -> handle.createQuery("SELECT role_id, module, level FROM guild_dashboard_permissions WHERE guild_id = :guildId")
                .bind("guildId", guildId)
                .map((rs, ctx) -> new Object[]{rs.getLong("role_id"), rs.getString("module"), rs.getString("level")})
                .forEach(row -> {
                    try {
                        result.computeIfAbsent((Long) row[0], key -> new HashMap<>()).put((String) row[1], Level.valueOf((String) row[2]));
                    } catch (IllegalArgumentException ignored) {
                        result.computeIfAbsent((Long) row[0], key -> new HashMap<>());
                    }
                }));
        return result;
    }

    public void save(long guildId, Map<Long, Map<String, Level>> permissions) {
        jdbi.useTransaction(handle -> {
            handle.createUpdate("INSERT IGNORE INTO guild_settings (guild_id) VALUES (:guildId)").bind("guildId", guildId).execute();
            handle.createUpdate("DELETE FROM guild_dashboard_permissions WHERE guild_id = :guildId").bind("guildId", guildId).execute();
            var batch = handle.prepareBatch("""
                    INSERT INTO guild_dashboard_permissions (guild_id, role_id, module, level) VALUES (:guildId, :roleId, :module, :level)""");
            boolean any = false;
            for (var role : permissions.entrySet()) {
                for (var module : role.getValue().entrySet()) {
                    if (module.getValue() == Level.EDIT) {
                        continue;
                    }
                    batch.bind("guildId", guildId).bind("roleId", role.getKey()).bind("module", module.getKey())
                            .bind("level", module.getValue().name()).add();
                    any = true;
                }
            }
            if (any) {
                batch.execute();
            }
        });
    }
}
