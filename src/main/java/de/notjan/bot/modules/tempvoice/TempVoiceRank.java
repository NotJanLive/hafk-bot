package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.access.DashboardAccess.Grant;

enum TempVoiceRank {
    MEMBER,
    TEAM,
    ADMIN,
    OWNER;

    static TempVoiceRank of(Grant grant, boolean manager) {
        if (grant == null || !manager) {
            return MEMBER;
        }
        return switch (grant) {
            case OWNER -> OWNER;
            case ADMINISTRATOR -> ADMIN;
            case MANAGE_SERVER, DASHBOARD_ROLE -> TEAM;
        };
    }

    boolean mayActOn(TempVoiceRank target) {
        return compareTo(target) >= 0;
    }
}
