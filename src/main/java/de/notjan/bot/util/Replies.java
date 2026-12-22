package de.notjan.bot.util;

import de.notjan.bot.core.component.ComponentId;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback;

import java.awt.Color;
import java.util.List;

public final class Replies {

    private Replies() {
    }

    public static void success(IReplyCallback event, String message) {
        send(event, embed(Brand.PRIMARY, message));
    }

    public static void embed(IReplyCallback event, MessageEmbed embed) {
        send(event, embed);
    }

    public static void error(IReplyCallback event, String message) {
        send(event, embed(Brand.DANGER, message));
    }

    public static void confirm(IReplyCallback event, String question, ComponentId confirm, ComponentId cancel) {
        MessageEmbed embed = embed(Brand.DANGER, question);
        ActionRow buttons = ActionRow.of(Button.danger(confirm.toString(), "Endgültig löschen"), Button.secondary(cancel.toString(), "Abbrechen"));
        if (event.isAcknowledged()) {
            event.getHook().sendMessageEmbeds(embed).setComponents(buttons).setEphemeral(true).queue();
        } else {
            event.replyEmbeds(embed).setComponents(buttons).setEphemeral(true).queue();
        }
    }

    public static void resolve(ButtonInteractionEvent event, String message) {
        event.getHook().editOriginalEmbeds(embed(Brand.PRIMARY, message)).setComponents(List.of()).queue();
    }

    private static MessageEmbed embed(Color color, String message) {
        return new EmbedBuilder().setColor(color).setDescription(message).build();
    }

    private static void send(IReplyCallback event, MessageEmbed embed) {
        if (event.isAcknowledged()) {
            event.getHook().sendMessageEmbeds(embed).setEphemeral(true).queue();
        } else {
            event.replyEmbeds(embed).setEphemeral(true).queue();
        }
    }
}
