package de.notjan.bot.modules.embeds;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.ModuleAccess;
import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.core.command.SlashCommand;
import de.notjan.bot.message.BotMessage;
import de.notjan.bot.util.Replies;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.attribute.IPostContainer;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class EmbedCommand implements SlashCommand {

    static final String UNKNOWN_MESSAGE = "Diese Nachricht wurde nicht über das Embed-Modul gesendet.";
    private static final int LIST_LIMIT = 15;
    private static final Pattern MESSAGE_ID = Pattern.compile("(\\d{17,20})/?$");

    private final EmbedService embeds;
    private final AccessService access;

    EmbedCommand(EmbedService embeds, AccessService access) {
        this.embeds = embeds;
        this.access = access;
    }

    @Override
    public SlashCommandData data() {
        return Commands.slash("embed", "Eingebettete Nachrichten erstellen, senden und bearbeiten")
                .setContexts(InteractionContextType.GUILD)
                .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER))
                .addSubcommands(
                        new SubcommandData("create", "Erstellt ein Embed und sendet es in einen Kanal, Thread oder ein Forum")
                                .addOptions(channelOption(), titleOption()),
                        new SubcommandData("template", "Sendet eine gespeicherte Vorlage in einen Kanal, Thread oder ein Forum")
                                .addOptions(new OptionData(OptionType.STRING, "name", "Name der Vorlage", true, true), channelOption(),
                                        titleOption()),
                        new SubcommandData("list", "Zeigt die zuletzt gesendeten Embeds"),
                        new SubcommandData("edit", "Bearbeitet ein vom Bot gesendetes Embed").addOptions(messageOption()),
                        new SubcommandData("save", "Speichert ein gesendetes Embed als Vorlage").addOptions(messageOption()),
                        new SubcommandData("delete", "Löscht ein gesendetes Embed nach einer Rückfrage").addOptions(messageOption()));
    }

    private static OptionData channelOption() {
        return new OptionData(OptionType.CHANNEL, "channel", "Zielkanal, Thread oder Forum (Standard: dieser Kanal)", false)
                .setChannelTypes(ChannelType.TEXT, ChannelType.NEWS, ChannelType.FORUM, ChannelType.MEDIA, ChannelType.GUILD_PUBLIC_THREAD,
                        ChannelType.GUILD_NEWS_THREAD);
    }

    private static OptionData titleOption() {
        return new OptionData(OptionType.STRING, "title", "Titel des neuen Beitrags, nur bei Forum-Kanälen", false).setMaxLength(100);
    }

    private static OptionData messageOption() {
        return new OptionData(OptionType.STRING, "message", "Embed aus der Liste wählen oder Link bzw. ID einfügen", true, true);
    }

    static boolean isForum(GuildChannel channel) {
        return channel instanceof IPostContainer;
    }

    @Override
    public void execute(SlashCommandInteractionEvent event) {
        Guild guild = event.getGuild();
        requireAccess(access, guild, event.getUser().getIdLong());
        switch (event.getSubcommandName()) {
            case "create" -> create(event, target(event), text(event, "title"));
            case "template" -> sendTemplate(event, guild, text(event, "name"), target(event), text(event, "title"));
            case "list" -> list(event, guild);
            case "edit" -> event.replyModal(EmbedComponentHandler.editModal(message(event, guild))).queue();
            case "save" -> event.replyModal(EmbedComponentHandler.templateModal(message(event, guild))).queue();
            case "delete" -> EmbedComponentHandler.askDelete(event, message(event, guild));
            case null, default -> Replies.error(event, "Unbekannter Befehl.");
        }
    }

    private static GuildChannel target(SlashCommandInteractionEvent event) {
        return event.getOption("channel") == null ? event.getGuildChannel() : event.getOption("channel").getAsChannel();
    }

    private static String text(SlashCommandInteractionEvent event, String option) {
        return event.getOption(option) == null ? null : event.getOption(option).getAsString().strip();
    }

    private static void create(SlashCommandInteractionEvent event, GuildChannel channel, String title) {
        boolean forum = isForum(channel);
        EmbedComponentHandler.rememberTitle(event.getUser().getIdLong(), channel.getIdLong(), forum ? title : null);
        event.replyModal(EmbedComponentHandler.createModal(channel.getIdLong(), forum && (title == null || title.isEmpty()))).queue();
    }

    private void sendTemplate(SlashCommandInteractionEvent event, Guild guild, String name, GuildChannel channel, String title) {
        EmbedTemplate template = embeds.findTemplateByName(guild.getIdLong(), name, event.getUser().getIdLong())
                .orElseThrow(() -> new UserFacingException("Es gibt keine Vorlage mit dem Namen „" + name + "“."));
        event.deferReply(true).queue();
        String postTitle = title == null || title.isEmpty() ? template.name() : title;
        BotMessage sent = embeds.send(guild, event.getUser().getIdLong(), Source.DISCORD, channel.getIdLong(), null,
                isForum(channel) ? postTitle : null, template.name(), template.payload());
        Replies.success(event, "Vorlage „" + template.name() + "“ gesendet: " + sent.jumpUrl());
    }

    private void list(SlashCommandInteractionEvent event, Guild guild) {
        List<BotMessage> sent = embeds.sent(guild.getIdLong());
        if (sent.isEmpty()) {
            Replies.success(event, "Noch keine Embeds gesendet. Mit `/embed create` erstellst du das erste.");
            return;
        }
        String lines = sent.stream().limit(LIST_LIMIT)
                .map(message -> "• [" + escape(shorten(message.label(), 60)) + "](" + message.jumpUrl() + ") in <#" + message.channelId() + "> · <t:"
                        + message.updatedAt().getEpochSecond() + ":R>")
                .collect(Collectors.joining("\n"));
        String more = sent.size() > LIST_LIMIT ? "\n\n… und " + (sent.size() - LIST_LIMIT) + " weitere im Dashboard." : "";
        Replies.success(event, "**Gesendete Embeds**\n" + lines + more
                + "\n\n-# Rechtsklick auf ein Embed → Apps: bearbeiten, als Vorlage speichern oder löschen.");
    }

    private BotMessage message(SlashCommandInteractionEvent event, Guild guild) {
        Matcher matcher = MESSAGE_ID.matcher(text(event, "message"));
        if (!matcher.find()) {
            throw new UserFacingException("Wähle ein Embed aus der Liste oder gib den Link oder die ID der Nachricht an.");
        }
        return embeds.findSentByMessageId(guild.getIdLong(), Long.parseLong(matcher.group(1)))
                .orElseThrow(() -> new UserFacingException(UNKNOWN_MESSAGE));
    }

    static String shorten(String text, int max) {
        return text.length() > max ? text.substring(0, max - 1) + "…" : text;
    }

    private static String escape(String text) {
        return text.replaceAll("([\\[\\]()*_`~|\\\\])", "\\\\$1");
    }

    @Override
    public void autocomplete(CommandAutoCompleteInteractionEvent event) {
        if (event.getGuild() == null || !access.can(event.getGuild(), event.getUser().getIdLong(), "embeds", ModuleAccess.Level.EDIT)) {
            event.replyChoices().queue();
            return;
        }
        String query = event.getFocusedOption().getValue().toLowerCase(Locale.ROOT);
        List<Command.Choice> choices = "message".equals(event.getFocusedOption().getName())
                ? messageChoices(event.getGuild(), query)
                : embeds.templates(event.getGuild().getIdLong(), event.getUser().getIdLong()).stream()
                        .map(EmbedTemplate::name)
                        .filter(name -> name.toLowerCase(Locale.ROOT).contains(query))
                        .limit(OptionData.MAX_CHOICES)
                        .map(name -> new Command.Choice(name, name))
                        .toList();
        event.replyChoices(choices).queue();
    }

    private List<Command.Choice> messageChoices(Guild guild, String query) {
        return embeds.sent(guild.getIdLong()).stream()
                .map(message -> {
                    GuildChannel channel = guild.getGuildChannelById(message.channelId());
                    String label = message.label() + " · #" + (channel == null ? "archiviert oder gelöscht" : channel.getName());
                    return new Command.Choice(shorten(label, OptionData.MAX_CHOICE_NAME_LENGTH), String.valueOf(message.messageId()));
                })
                .filter(choice -> choice.getName().toLowerCase(Locale.ROOT).contains(query))
                .limit(OptionData.MAX_CHOICES)
                .toList();
    }

    static void requireAccess(AccessService access, Guild guild, long userId) {
        if (!access.can(guild, userId, "embeds", ModuleAccess.Level.EDIT)) {
            throw new UserFacingException("Du hast keinen Zugriff auf die Embed-Verwaltung.");
        }
    }
}
