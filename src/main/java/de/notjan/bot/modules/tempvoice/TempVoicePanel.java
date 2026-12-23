package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.core.component.ComponentId;
import de.notjan.bot.modules.tempvoice.TempVoice.Channel;
import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import de.notjan.bot.util.Brand;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.emoji.Emoji;

import java.util.List;

final class TempVoicePanel {

    private TempVoicePanel() {
    }

    static MessageEmbed embed(Channel row, int limit) {
        return new EmbedBuilder()
                .setColor(Brand.PRIMARY)
                .setTitle("Dein Sprachkanal")
                .setDescription("Besitzer: <@" + row.ownerId() + ">\n"
                        + "Sichtbarkeit: **" + row.privacy().label() + "** · " + row.privacy().description() + "\n"
                        + "Plätze: **" + (limit == 0 ? "unbegrenzt" : limit) + "**\n"
                        + "Eingeladen: **" + row.trusted().size() + "** · Gesperrt: **" + row.blocked().size() + "**")
                .setFooter("Alles geht auch mit /voice. Der Kanal verschwindet, sobald er leer ist.")
                .build();
    }

    static MessageEmbed invite(Member actor, String url) {
        return new EmbedBuilder()
                .setColor(Brand.PRIMARY)
                .setDescription("**" + actor.getEffectiveName() + "** lädt dich auf **" + actor.getGuild().getName()
                        + "** in einen Sprachkanal ein.\n\n" + url)
                .build();
    }

    static List<ActionRow> components(Channel row) {
        StringSelectMenu.Builder privacy = StringSelectMenu.create(id("privacy", row)).setPlaceholder("Sichtbarkeit");
        for (Privacy value : Privacy.values()) {
            privacy.addOption(value.label(), value.name(), value.description(), Emoji.fromUnicode(value.emoji()));
        }
        privacy.setDefaultValues(row.privacy().name());
        return List.of(
                ActionRow.of(privacy.build()),
                ActionRow.of(
                        button(ButtonStyle.SECONDARY, "rename", row, "Umbenennen", "📝"),
                        button(ButtonStyle.SECONDARY, "limit", row, "Plätze", "👥"),
                        button(ButtonStyle.SECONDARY, "mute", row, "Stummschalten", "🔇"),
                        button(ButtonStyle.SECONDARY, "claim", row, "Übernehmen", "👑"),
                        button(ButtonStyle.SECONDARY, "transfer", row, "Übertragen", "🔁")),
                ActionRow.of(
                        button(ButtonStyle.PRIMARY, "invite", row, "Einladen", "📨"),
                        button(ButtonStyle.SECONDARY, "kick", row, "Rauswerfen", "👢"),
                        button(ButtonStyle.SECONDARY, "block", row, "Sperren", "🚫"),
                        button(ButtonStyle.SECONDARY, "access", row, "Zugriffe", "📋"),
                        button(ButtonStyle.DANGER, "delete", row, "Löschen", "🗑️")));
    }

    static String id(String action, Channel row) {
        return ComponentId.of(TempVoiceService.NAMESPACE, action, row.channelId()).toString();
    }

    private static Button button(ButtonStyle style, String action, Channel row, String label, String emoji) {
        return Button.of(style, id(action, row), label, Emoji.fromUnicode(emoji));
    }
}
