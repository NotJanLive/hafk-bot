package de.notjan.bot.modules.embeds;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.core.command.MessageCommand;
import de.notjan.bot.message.BotMessage;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent;
import net.dv8tion.jda.api.interactions.DiscordLocale;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;

final class EmbedMessageCommand implements MessageCommand {

    enum Action {
        EDIT("Edit embed", "Embed bearbeiten"),
        SAVE("Save embed as template", "Embed als Vorlage speichern"),
        DELETE("Delete embed", "Embed löschen");

        private final String name;
        private final String german;

        Action(String name, String german) {
            this.name = name;
            this.german = german;
        }
    }

    private final EmbedService embeds;
    private final AccessService access;
    private final Action action;

    EmbedMessageCommand(EmbedService embeds, AccessService access, Action action) {
        this.embeds = embeds;
        this.access = access;
        this.action = action;
    }

    @Override
    public CommandData data() {
        return Commands.message(action.name)
                .setNameLocalization(DiscordLocale.GERMAN, action.german)
                .setContexts(InteractionContextType.GUILD)
                .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER));
    }

    @Override
    public void execute(MessageContextInteractionEvent event) {
        EmbedCommand.requireAccess(access, event.getGuild(), event.getUser().getIdLong());
        BotMessage message = embeds.findSentByMessageId(event.getGuild().getIdLong(), event.getTarget().getIdLong())
                .orElseThrow(() -> new UserFacingException(EmbedCommand.UNKNOWN_MESSAGE));
        switch (action) {
            case EDIT -> event.replyModal(EmbedComponentHandler.editModal(message)).queue();
            case SAVE -> event.replyModal(EmbedComponentHandler.templateModal(message)).queue();
            case DELETE -> EmbedComponentHandler.delete(event, embeds, message);
        }
    }
}
