package de.notjan.bot.access;

import de.notjan.bot.access.ModuleAccess.Level;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleAccessTest {

    @Test
    void unconfiguredDashboardRoleGetsFullAccess() {
        Map<String, Level> levels = ModuleAccess.combine(List.of(1L), Set.of(1L), Map.of());

        assertTrue(levels.values().stream().allMatch(level -> level == Level.EDIT));
    }

    @Test
    void memberWithoutDashboardRoleGetsNothing() {
        Map<String, Level> levels = ModuleAccess.combine(List.of(2L), Set.of(1L), Map.of());

        assertTrue(levels.values().stream().allMatch(level -> level == Level.NONE));
    }

    @Test
    void highestLevelAcrossRolesWins() {
        Map<Long, Map<String, Level>> configured = Map.of(
                1L, Map.of("tickets", Level.NONE, "embeds", Level.VIEW),
                2L, Map.of("tickets", Level.VIEW, "embeds", Level.NONE));

        Map<String, Level> levels = ModuleAccess.combine(List.of(1L, 2L), Set.of(1L, 2L), configured);

        assertEquals(Level.VIEW, levels.get("tickets"));
        assertEquals(Level.VIEW, levels.get("embeds"));
        assertEquals(Level.EDIT, levels.get("polls"));
    }

    @Test
    void levelsCompareByStrength() {
        assertTrue(Level.EDIT.allows(Level.VIEW));
        assertTrue(Level.VIEW.allows(Level.VIEW));
        assertEquals(false, Level.VIEW.allows(Level.EDIT));
    }
}
