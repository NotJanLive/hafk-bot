package de.notjan.bot.modules.reactionroles;

import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReactionRoleCommandTest {

    @Test
    void commandIsValid() {
        List<String> names = new ReactionRoleCommand(null, null).data().getSubcommands().stream().map(SubcommandData::getName).toList();
        assertEquals(List.of("create", "list", "add", "remove", "delete"), names);
    }
}
