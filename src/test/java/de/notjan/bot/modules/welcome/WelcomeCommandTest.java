package de.notjan.bot.modules.welcome;

import de.notjan.bot.message.PayloadValidator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WelcomeCommandTest {

    @Test
    void commandIsValid() {
        assertEquals(5, new WelcomeCommand(null, null).data().getSubcommands().size());
    }

    @Test
    void defaultMessagesAreSendable() {
        WelcomeSettings settings = WelcomeSettings.defaults(1).withDefaultMessages();
        for (var payload : List.of(settings.payload(), settings.dmPayload(), settings.leavePayload())) {
            assertEquals(List.of(), PayloadValidator.validate(WelcomeService.sample(payload)));
        }
    }

    @Test
    void switchingOneMessageKeepsTheOthers() {
        WelcomeSettings settings = WelcomeSettings.defaults(1).withDefaultMessages().withJoin(true, 5L).withDm(true);
        assertTrue(settings.enabled() && settings.dmEnabled() && !settings.leaveEnabled());
        assertEquals(5L, settings.channelId());
        assertTrue(WelcomeCommand.describe(settings).contains("an in <#5>"));
    }
}
