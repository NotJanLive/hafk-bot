package de.notjan.bot.modules.polls;

import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PollCommandTest {

    @Test
    void commandIsValid() {
        assertEquals(List.of("create", "list", "manage"),
                new PollCommand(null).data().getSubcommands().stream().map(SubcommandData::getName).toList());
    }
}
