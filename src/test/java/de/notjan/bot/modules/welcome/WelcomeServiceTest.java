package de.notjan.bot.modules.welcome;

import de.notjan.bot.message.MessagePayload;
import de.notjan.bot.message.MessagePayload.Embed;
import de.notjan.bot.message.MessagePayload.Media;
import de.notjan.bot.message.PayloadValidator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WelcomeServiceTest {

    private static final MessagePayload PAYLOAD = new MessagePayload("{user}", List.of(new Embed("Willkommen auf {server}",
            "Du bist Nummer {membercount}", null, 0x5b6cff, null, null, null, new Media("{user.avatar}"), null, List.of())));

    @Test
    void placeholderAvatarPassesValidation() {
        assertTrue(PayloadValidator.validate(WelcomeService.sample(PAYLOAD)).isEmpty());
    }

    @Test
    void fillsTextAndUrlPlaceholders() {
        MessagePayload filled = WelcomeService.fill(PAYLOAD, Map.of("{user}", "<@1>", "{server}", "HAF", "{membercount}", "5",
                "{user.avatar}", "https://example.com/a.png"));

        assertEquals("<@1>", filled.content());
        assertEquals("Willkommen auf HAF", filled.firstEmbed().title());
        assertEquals("Du bist Nummer 5", filled.firstEmbed().description());
        assertEquals("https://example.com/a.png", filled.firstEmbed().thumbnail().url());
    }
}
