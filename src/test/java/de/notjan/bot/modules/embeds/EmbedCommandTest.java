package de.notjan.bot.modules.embeds;

import de.notjan.bot.message.BotMessage;
import de.notjan.bot.message.MessagePayload;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmbedCommandTest {

    @Test
    void offersEveryEmbedActionAsSubcommand() {
        Set<String> names = new EmbedCommand(null, null).data().getSubcommands().stream()
                .map(SubcommandData::getName)
                .collect(Collectors.toSet());
        assertEquals(Set.of("create", "template", "list", "edit", "save", "delete"), names);
    }

    @Test
    void messageCommandsHaveDistinctNames() {
        List<String> names = Arrays.stream(EmbedMessageCommand.Action.values())
                .map(action -> new EmbedMessageCommand(null, null, action).data().getName())
                .toList();
        assertEquals(3, Set.copyOf(names).size());
    }

    @Test
    void templateModalAcceptsLongestLabel() {
        BotMessage message = new BotMessage(1, 2, 3, 4, "embeds", "x".repeat(100), new MessagePayload("Hallo", List.of()), 5, Instant.EPOCH,
                Instant.EPOCH);
        assertTrue(EmbedComponentHandler.templateModal(message).getId().startsWith("embed:save:"));
    }

    @Test
    void forumModalRequiresTitle() {
        assertEquals("Neuer Forum-Beitrag", EmbedComponentHandler.createModal(1, true).getTitle());
        assertEquals("Neues Embed", EmbedComponentHandler.createModal(1, false).getTitle());
    }

    @Test
    void shortensLongLabels() {
        assertEquals("abc…", EmbedCommand.shorten("abcdef", 4));
        assertEquals("abcd", EmbedCommand.shorten("abcd", 4));
    }
}
