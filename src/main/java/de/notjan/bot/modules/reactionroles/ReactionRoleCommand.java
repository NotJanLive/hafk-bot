package de.notjan.bot.modules.reactionroles;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.ModuleAccess.Level;
import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.core.command.SlashCommand;
import de.notjan.bot.core.component.ComponentId;
import de.notjan.bot.message.MessagePayload;
import de.notjan.bot.message.MessagePayload.Embed;
import de.notjan.bot.modules.reactionroles.ReactionRolePanel.Draft;
import de.notjan.bot.modules.reactionroles.ReactionRolePanel.Mode;
import de.notjan.bot.modules.reactionroles.ReactionRolePanel.Option;
import de.notjan.bot.modules.reactionroles.ReactionRolePanel.Type;
import de.notjan.bot.util.Replies;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class ReactionRoleCommand implements SlashCommand {

    private static final int CREATE_ROLES = 5;
    private static final int LIST_LIMIT = 15;

    private final ReactionRoleService service;
    private final AccessService access;

    ReactionRoleCommand(ReactionRoleService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    @Override
    public SlashCommandData data() {
        SubcommandData create = new SubcommandData("create", "Erstellt ein Panel, über das sich Mitglieder Rollen geben")
                .addOptions(
                        new OptionData(OptionType.STRING, "title", "Überschrift des Panels", true).setMaxLength(100),
                        new OptionData(OptionType.ROLE, "role1", "Erste Rolle", true));
        IntStream.rangeClosed(2, CREATE_ROLES)
                .forEach(number -> create.addOption(OptionType.ROLE, "role" + number, number + ". Rolle", false));
        create.addOptions(
                new OptionData(OptionType.STRING, "description", "Text unter der Überschrift", false).setMaxLength(1000),
                new OptionData(OptionType.CHANNEL, "channel", "Zielkanal oder Thread (Standard: dieser Kanal)", false)
                        .setChannelTypes(ChannelType.TEXT, ChannelType.NEWS, ChannelType.GUILD_PUBLIC_THREAD, ChannelType.GUILD_NEWS_THREAD),
                new OptionData(OptionType.STRING, "type", "Darstellung (Standard: Buttons)", false)
                        .addChoice("Buttons", Type.BUTTONS.name())
                        .addChoice("Auswahlmenü", Type.SELECT.name()),
                new OptionData(OptionType.STRING, "mode", "Wie viele Rollen möglich sind (Standard: beliebig viele)", false)
                        .addChoice("Beliebig viele", Mode.NORMAL.name())
                        .addChoice("Nur eine", Mode.UNIQUE.name())
                        .addChoice("Bestätigen: nur geben, nicht entfernen", Mode.VERIFY.name()));
        return Commands.slash("reaction-roles", "Panels zum Selbstvergeben von Rollen verwalten")
                .setContexts(InteractionContextType.GUILD)
                .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER))
                .addSubcommands(
                        create,
                        new SubcommandData("list", "Zeigt alle Panels"),
                        new SubcommandData("add", "Fügt einem Panel eine Rolle hinzu").addOptions(
                                panelOption(),
                                new OptionData(OptionType.ROLE, "role", "Rolle", true),
                                new OptionData(OptionType.STRING, "label", "Beschriftung (Standard: Name der Rolle)", false)
                                        .setMaxLength(ReactionRoleService.MAX_LABEL),
                                new OptionData(OptionType.STRING, "emoji", "Emoji, bei Reaktions-Panels Pflicht", false)),
                        new SubcommandData("remove", "Entfernt eine Rolle aus einem Panel").addOptions(
                                panelOption(),
                                new OptionData(OptionType.ROLE, "role", "Rolle", true)),
                        new SubcommandData("delete", "Löscht ein Panel nach einer Rückfrage").addOptions(panelOption()));
    }

    private static OptionData panelOption() {
        return new OptionData(OptionType.STRING, "panel", "Panel", true, true);
    }

    @Override
    public void execute(SlashCommandInteractionEvent event) {
        event.deferReply(true).queue();
        Guild guild = event.getGuild();
        long userId = event.getUser().getIdLong();
        String action = event.getSubcommandName() == null ? "" : event.getSubcommandName();
        access.require(guild, userId, ReactionRoleService.MODULE, "list".equals(action) ? Level.VIEW : Level.EDIT);
        switch (action) {
            case "create" -> {
                ReactionRolePanel panel = service.create(guild, userId, Source.DISCORD, draft(event));
                Replies.success(event, "Panel erstellt: " + panel.message().jumpUrl()
                        + "\n\n-# Weitere Rollen fügst du mit `/reaction-roles add` hinzu, Emojis und Farben im Dashboard.");
            }
            case "list" -> list(event, guild);
            case "add" -> {
                ReactionRolePanel panel = panel(event, guild);
                Role role = event.getOption("role").getAsRole();
                if (panel.option(role.getIdLong()).isPresent()) {
                    throw new UserFacingException(role.getAsMention() + " ist schon in diesem Panel.");
                }
                List<Option> options = new ArrayList<>(panel.options());
                options.add(option(role, event.getOption("label", role.getName(), OptionMapping::getAsString),
                        event.getOption("emoji", null, OptionMapping::getAsString)));
                service.update(guild, userId, Source.DISCORD, panel.id(), withOptions(panel, options));
                Replies.success(event, role.getAsMention() + " hinzugefügt: " + panel.message().jumpUrl());
            }
            case "remove" -> {
                ReactionRolePanel panel = panel(event, guild);
                Role role = event.getOption("role").getAsRole();
                if (panel.option(role.getIdLong()).isEmpty()) {
                    throw new UserFacingException(role.getAsMention() + " ist nicht in diesem Panel.");
                }
                if (panel.options().size() == 1) {
                    throw new UserFacingException("Das ist die letzte Rolle. Lösche das Panel stattdessen mit `/reaction-roles delete`.");
                }
                List<Option> options = panel.options().stream().filter(option -> option.roleId() != role.getIdLong()).toList();
                service.update(guild, userId, Source.DISCORD, panel.id(), withOptions(panel, options));
                Replies.success(event, role.getAsMention() + " entfernt: " + panel.message().jumpUrl());
            }
            case "delete" -> {
                ReactionRolePanel panel = panel(event, guild);
                Replies.confirm(event, "**Panel „" + panel.message().label() + "“ wirklich löschen?**\n" + panel.message().jumpUrl()
                                + "\n\nDie Nachricht wird auch in Discord gelöscht. Bereits vergebene Rollen bleiben erhalten.",
                        ComponentId.of(ReactionRoleService.NAMESPACE, "delete", panel.id()),
                        ComponentId.of(ReactionRoleService.NAMESPACE, "keep"));
            }
            default -> Replies.error(event, "Unbekannter Befehl.");
        }
    }

    @Override
    public void autocomplete(CommandAutoCompleteInteractionEvent event) {
        if (event.getGuild() == null
                || !access.can(event.getGuild(), event.getUser().getIdLong(), ReactionRoleService.MODULE, Level.EDIT)) {
            event.replyChoices().queue();
            return;
        }
        String query = event.getFocusedOption().getValue().toLowerCase(Locale.ROOT);
        event.replyChoices(service.list(event.getGuild().getIdLong()).stream()
                .filter(panel -> panel.message().label().toLowerCase(Locale.ROOT).contains(query))
                .limit(OptionData.MAX_CHOICES)
                .map(panel -> new Command.Choice(panel.message().label(), String.valueOf(panel.id())))
                .toList()).queue();
    }

    private void list(SlashCommandInteractionEvent event, Guild guild) {
        List<ReactionRolePanel> panels = service.list(guild.getIdLong());
        if (panels.isEmpty()) {
            Replies.success(event, "Noch keine Panels. Mit `/reaction-roles create` erstellst du das erste.");
            return;
        }
        Replies.success(event, "**Reaction-Role-Panels (" + panels.size() + ")**\n" + panels.stream().limit(LIST_LIMIT)
                .map(panel -> "• **" + panel.message().label() + "** · " + panel.options().size()
                        + (panel.options().size() == 1 ? " Rolle" : " Rollen") + " · " + panel.message().jumpUrl())
                .collect(Collectors.joining("\n"))
                + (panels.size() > LIST_LIMIT ? "\n\n… und " + (panels.size() - LIST_LIMIT) + " weitere im Dashboard." : ""));
    }

    private ReactionRolePanel panel(SlashCommandInteractionEvent event, Guild guild) {
        String value = event.getOption("panel").getAsString().strip();
        if (value.matches("\\d{1,18}")) {
            return service.require(guild.getIdLong(), Long.parseLong(value));
        }
        return service.list(guild.getIdLong()).stream()
                .filter(panel -> panel.message().label().equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> new UserFacingException("Wähle ein Panel aus der Liste."));
    }

    private static Draft draft(SlashCommandInteractionEvent event) {
        String title = event.getOption("title").getAsString().strip();
        String description = event.getOption("description", null, OptionMapping::getAsString);
        GuildChannel channel = event.getOption("channel") == null ? event.getGuildChannel() : event.getOption("channel").getAsChannel();
        List<Option> options = IntStream.rangeClosed(1, CREATE_ROLES)
                .mapToObj(number -> event.getOption("role" + number))
                .filter(mapping -> mapping != null)
                .map(OptionMapping::getAsRole)
                .map(role -> option(role, role.getName(), null))
                .toList();
        return new Draft(channel.getIdLong(), title,
                event.getOption("type", Type.BUTTONS, mapping -> Type.valueOf(mapping.getAsString())),
                event.getOption("mode", Mode.NORMAL, mapping -> Mode.valueOf(mapping.getAsString())),
                new MessagePayload(null, List.of(new Embed(title, description, null, 0x5B6CFF, null, null, null, null, null, List.of()))),
                options);
    }

    private static Option option(Role role, String label, String emoji) {
        String text = label.length() > ReactionRoleService.MAX_LABEL ? label.substring(0, ReactionRoleService.MAX_LABEL) : label;
        return new Option(role.getIdLong(), text, emoji == null || emoji.isBlank() ? null : emoji.strip(), null, null);
    }

    static Draft withOptions(ReactionRolePanel panel, List<Option> options) {
        return new Draft(panel.message().channelId(), panel.message().label(), panel.type(), panel.mode(), panel.message().payload(), options);
    }
}
