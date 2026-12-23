package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import de.notjan.bot.modules.tempvoice.TempVoicePermissions.Access;
import de.notjan.bot.modules.tempvoice.TempVoicePermissions.Overwrite;
import net.dv8tion.jda.api.Permission;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.notjan.bot.modules.tempvoice.TempVoicePermissions.CONNECT;
import static de.notjan.bot.modules.tempvoice.TempVoicePermissions.VIEW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TempVoicePermissionsTest {

    private static final long EVERYONE = 1;
    private static final long BOT = 2;
    private static final long OWNER = 3;
    private static final long GUEST = 4;
    private static final long BLOCKED = 5;
    private static final long TEAM = 6;
    private static final long MEMBER_ROLE = 7;
    private static final long SPEAK = Permission.VOICE_SPEAK.getRawValue();
    private static final long ALL = Permission.getRaw(Permission.values());

    private static Access access(Privacy privacy) {
        return new Access(EVERYONE, BOT, OWNER, privacy, Set.of(GUEST), Set.of(BLOCKED), Set.of(TEAM));
    }

    @Test
    void publicChannelKeepsAccessOfTheJoinChannel() {
        var result = TempVoicePermissions.compute(List.of(new Overwrite(true, EVERYONE, 0, VIEW),
                new Overwrite(true, MEMBER_ROLE, VIEW | CONNECT, 0)), ALL, access(Privacy.PUBLIC));

        assertEquals(new Overwrite(true, EVERYONE, 0, VIEW), result.get(EVERYONE));
        assertEquals(new Overwrite(true, MEMBER_ROLE, VIEW | CONNECT, 0), result.get(MEMBER_ROLE));
        assertFalse(result.containsKey(TEAM));
    }

    @Test
    void lockedChannelOnlyAdmitsOwnerGuestsAndTeam() {
        var result = TempVoicePermissions.compute(List.of(new Overwrite(true, MEMBER_ROLE, VIEW | CONNECT, 0)), ALL, access(Privacy.LOCKED));

        assertEquals(new Overwrite(true, EVERYONE, 0, CONNECT), result.get(EVERYONE));
        assertEquals(new Overwrite(true, MEMBER_ROLE, VIEW, 0), result.get(MEMBER_ROLE));
        assertEquals(new Overwrite(true, TEAM, VIEW | CONNECT, 0), result.get(TEAM));
        assertEquals(new Overwrite(false, OWNER, VIEW | CONNECT, 0), result.get(OWNER));
        assertEquals(new Overwrite(false, GUEST, VIEW | CONNECT, 0), result.get(GUEST));
        assertEquals(new Overwrite(false, BLOCKED, 0, CONNECT), result.get(BLOCKED));
    }

    @Test
    void hiddenChannelIsInvisibleForRolesOfTheJoinChannel() {
        var result = TempVoicePermissions.compute(List.of(new Overwrite(true, MEMBER_ROLE, VIEW | CONNECT, 0)), ALL, access(Privacy.HIDDEN));

        assertEquals(new Overwrite(true, EVERYONE, 0, VIEW | CONNECT), result.get(EVERYONE));
        assertEquals(new Overwrite(true, MEMBER_ROLE, 0, 0), result.get(MEMBER_ROLE));
    }

    @Test
    void mutedRoleStaysMutedButEveryoneMaySpeak() {
        var result = TempVoicePermissions.compute(List.of(new Overwrite(true, EVERYONE, 0, SPEAK), new Overwrite(true, MEMBER_ROLE, 0, SPEAK)),
                ALL, access(Privacy.PUBLIC));

        assertEquals(0, result.get(EVERYONE).deny());
        assertEquals(SPEAK, result.get(MEMBER_ROLE).deny());
    }

    @Test
    void inviteCannotLiftAnAdminBan() {
        var result = TempVoicePermissions.compute(List.of(new Overwrite(false, GUEST, 0, CONNECT)), ALL, access(Privacy.LOCKED));

        assertEquals(new Overwrite(false, GUEST, 0, CONNECT), result.get(GUEST));
    }

    @Test
    void onlyGrantsWhatTheBotHasAndCoversEverythingItSets() {
        long deafen = Permission.VOICE_DEAF_OTHERS.getRawValue();
        long invite = Permission.CREATE_INSTANT_INVITE.getRawValue();
        long granted = TempVoicePermissions.BOT | invite | Permission.MANAGE_ROLES.getRawValue();
        Map<Long, Overwrite> result = TempVoicePermissions.compute(
                List.of(new Overwrite(true, MEMBER_ROLE, deafen | Permission.MANAGE_ROLES.getRawValue(), invite)), granted, access(Privacy.HIDDEN));

        assertEquals(new Overwrite(true, MEMBER_ROLE, 0, invite), result.get(MEMBER_ROLE));
        long self = result.get(BOT).allow();
        for (Overwrite overwrite : result.values()) {
            assertEquals(0, (overwrite.allow() | overwrite.deny()) & ~self);
        }
    }
}
