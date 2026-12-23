package de.notjan.bot.core.command;

import net.dv8tion.jda.api.events.interaction.command.UserContextInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;

public interface UserCommand {

    CommandData data();

    void execute(UserContextInteractionEvent event);

    default String name() {
        return data().getName();
    }
}
