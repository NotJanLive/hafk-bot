package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.access.DashboardAccess.Grant;
import de.notjan.bot.modules.tempvoice.TempVoice.Channel;
import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import de.notjan.bot.modules.tempvoice.TempVoice.Profile;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.interactions.DiscordLocale;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TempVoiceRulesTest {

    private static final Channel CHANNEL = new Channel(10, 1, 5L, 100, 1, Privacy.LOCKED, Set.of(200L), Set.of(300L), null, Instant.EPOCH);

    @Test
    void commandAndPanelAreValid() {
        assertEquals(15, new TempVoiceCommand(null, null).data().getSubcommands().size());
        assertEquals(3, TempVoicePanel.components(CHANNEL).size());
        assertTrue(TempVoicePanel.embed(CHANNEL, 0).getDescription().contains("unbegrenzt"));
        assertEquals("Kanal umbenennen", TempVoiceComponentHandler.renameModal(Long.MAX_VALUE).getTitle());
        assertEquals("Plätze festlegen", TempVoiceComponentHandler.limitModal(Long.MAX_VALUE).getTitle());
    }

    @Test
    void rendersNames() {
        assertEquals("🔊 Jan", TempVoiceNames.render(TempVoiceNames.DEFAULT_PATTERN, "Jan", "notjan", 1));
        assertEquals("Talk 3 notjan", TempVoiceNames.render("Talk {number}  {user.tag}", "Jan", "notjan", 3));
        assertEquals("Sprachkanal", TempVoiceNames.render("{user.name}", "  ", "notjan", 1));
        assertEquals(100, TempVoiceNames.clean("x".repeat(150)).length());
        assertEquals(99, TempVoiceNames.clean("x".repeat(99) + "🔊").length());
    }

    @Test
    void reusesTheSmallestFreeNumber() {
        assertEquals(1, TempVoiceNames.nextNumber(List.of()));
        assertEquals(2, TempVoiceNames.nextNumber(List.of(1, 3)));
    }

    @Test
    void limitsRenamesPerChannel() {
        RenameLimiter limiter = new RenameLimiter();
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        limiter.record(1, start);
        assertEquals(Optional.empty(), limiter.blockedUntil(1, start));
        limiter.record(1, start.plusSeconds(60));
        assertEquals(Optional.of(start.plus(Duration.ofMinutes(10))), limiter.blockedUntil(1, start.plusSeconds(120)));
        assertEquals(Optional.empty(), limiter.blockedUntil(2, start.plusSeconds(120)));
        assertEquals(Optional.empty(), limiter.blockedUntil(1, start.plus(Duration.ofMinutes(10))));
    }

    @Test
    void invitationAndBlockExcludeEachOther() {
        assertEquals(Set.of(200L, 300L), CHANNEL.withTrusted(Set.of(300L)).trusted());
        assertEquals(Set.of(), CHANNEL.withTrusted(Set.of(300L)).blocked());
        Profile profile = Profile.empty(1, 100).withTrusted(Set.of(7L)).withBlocked(Set.of(7L));
        assertEquals(Set.of(), profile.trusted());
        assertEquals(Set.of(7L), profile.blocked());
    }

    @Test
    void previousOwnerKeepsAccess() {
        Channel transferred = CHANNEL.withOwner(300);
        assertEquals(300, transferred.ownerId());
        assertEquals(Set.of(100L, 200L), transferred.trusted());
        assertEquals(Set.of(), transferred.blocked());
    }

    @Test
    void parsesLimits() {
        assertEquals(0, TempVoiceInteractions.parseLimit(" "));
        assertEquals(12, TempVoiceInteractions.parseLimit(" 12 "));
        assertThrows(UserFacingException.class, () -> TempVoiceInteractions.parseLimit("viele"));
    }

    @Test
    void userCommandsHaveValidUniqueNames() {
        var data = Arrays.stream(TempVoiceUserCommand.Action.values())
                .map(action -> new TempVoiceUserCommand(null, action).data()).toList();

        assertEquals(data.size(), data.stream().map(command -> command.getName()).distinct().count());
        assertEquals(data.size(), data.stream()
                .map(command -> command.getNameLocalizations().toMap().get(DiscordLocale.GERMAN)).distinct().count());
    }

    @Test
    void onlyEqualOrLowerRanksCanBeModerated() {
        assertEquals(TempVoiceRank.MEMBER, TempVoiceRank.of(null, false));
        assertEquals(TempVoiceRank.MEMBER, TempVoiceRank.of(Grant.DASHBOARD_ROLE, false));
        assertEquals(TempVoiceRank.TEAM, TempVoiceRank.of(Grant.DASHBOARD_ROLE, true));
        assertEquals(TempVoiceRank.TEAM, TempVoiceRank.of(Grant.MANAGE_SERVER, true));
        assertEquals(TempVoiceRank.ADMIN, TempVoiceRank.of(Grant.ADMINISTRATOR, true));
        assertEquals(TempVoiceRank.OWNER, TempVoiceRank.of(Grant.OWNER, true));
        for (TempVoiceRank actor : TempVoiceRank.values()) {
            for (TempVoiceRank target : TempVoiceRank.values()) {
                assertEquals(actor.ordinal() >= target.ordinal(), actor.mayActOn(target));
            }
        }
    }
}
