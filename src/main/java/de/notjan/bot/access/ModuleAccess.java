package de.notjan.bot.access;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ModuleAccess {

    public enum Level {
        NONE,
        VIEW,
        EDIT;

        public boolean allows(Level required) {
            return ordinal() >= required.ordinal();
        }
    }

    public static final List<String> MODULES = List.of("embeds", "reaction-roles", "tickets", "polls", "welcome", "temp-voice", "audit-log");

    private ModuleAccess() {
    }

    public static boolean isModule(String module) {
        return MODULES.contains(module);
    }

    public static Map<String, Level> full() {
        Map<String, Level> levels = new LinkedHashMap<>();
        MODULES.forEach(module -> levels.put(module, Level.EDIT));
        return levels;
    }

    public static Map<String, Level> combine(Collection<Long> memberRoleIds, Collection<Long> dashboardRoleIds,
                                             Map<Long, Map<String, Level>> configured) {
        Map<String, Level> levels = new LinkedHashMap<>();
        MODULES.forEach(module -> levels.put(module, Level.NONE));
        for (long roleId : memberRoleIds) {
            if (!dashboardRoleIds.contains(roleId)) {
                continue;
            }
            Map<String, Level> role = configured.getOrDefault(roleId, Map.of());
            for (String module : MODULES) {
                Level level = role.getOrDefault(module, Level.EDIT);
                if (level.ordinal() > levels.get(module).ordinal()) {
                    levels.put(module, level);
                }
            }
        }
        return levels;
    }
}
