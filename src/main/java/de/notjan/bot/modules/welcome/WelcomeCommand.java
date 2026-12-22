package de.notjan.bot.modules.welcome;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.ModuleAccess.Level;
import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.core.command.SlashCommand;
import de.notjan.bot.util.Replies;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;

import java.util.stream.Collectors;

final class WelcomeCommand implements SlashCommand {

    private final WelcomeService service;
    private final AccessService access;

    WelcomeCommand(WelcomeService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    @Override
    public SlashCommandData data() {
        return Commands.slash("welcome", "Begrüßung und Abschied verwalten")
                .setContexts(InteractionContextType.GUILD)
                .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER))
                .addSubcommands(
                        new SubcommandData("status", "Zeigt, was gerade eingestellt ist"),
                        new SubcommandData("join", "Schaltet die Begrüßung im Kanal ein oder aus").addOptions(enabledOption(), channelOption()),
                        new SubcommandData("dm", "Schaltet die Direktnachricht an neue Mitglieder ein oder aus").addOptions(enabledOption()),
                        new SubcommandData("leave", "Schaltet die Abschiedsnachricht ein oder aus").addOptions(enabledOption(), channelOption()),
                        new SubcommandData("test", "Sendet eine Nachricht testweise mit deinen Daten")
                                .addOptions(new OptionData(OptionType.STRING, "message", "Welche Nachricht", true)
                                        .addChoice("Begrüßung", "join")
                                        .addChoice("Direktnachricht", "dm")
                                        .addChoice("Abschied", "leave")));
    }

    private static OptionData enabledOption() {
        return new OptionData(OptionType.BOOLEAN, "enabled", "An oder aus", true);
    }

    private static OptionData channelOption() {
        return new OptionData(OptionType.CHANNEL, "channel", "Kanal (Standard: der eingestellte, sonst dieser)", false)
                .setChannelTypes(ChannelType.TEXT, ChannelType.NEWS);
    }

    @Override
    public void execute(SlashCommandInteractionEvent event) {
        event.deferReply(true).queue();
        Guild guild = event.getGuild();
        long userId = event.getUser().getIdLong();
        String action = event.getSubcommandName() == null ? "" : event.getSubcommandName();
        access.require(guild, userId, WelcomeService.MODULE, "status".equals(action) ? Level.VIEW : Level.EDIT);
        WelcomeSettings current = service.settings(guild.getIdLong()).withDefaultMessages();
        boolean enabled = event.getOption("enabled", false, OptionMapping::getAsBoolean);
        switch (action) {
            case "status" -> Replies.success(event, describe(current));
            case "join" -> {
                Long channel = channel(event, current.channelId(), enabled);
                Replies.success(event, describe(service.save(guild, userId, Source.DISCORD, current.withJoin(enabled, channel))));
            }
            case "dm" -> Replies.success(event, describe(service.save(guild, userId, Source.DISCORD, current.withDm(enabled))));
            case "leave" -> {
                Long channel = channel(event, current.leaveChannelId(), enabled);
                Replies.success(event, describe(service.save(guild, userId, Source.DISCORD, current.withLeave(enabled, channel))));
            }
            case "test" -> {
                service.sendTest(guild, event.getMember(), current, event.getOption("message").getAsString());
                Replies.success(event, "Testnachricht gesendet.");
            }
            default -> Replies.error(event, "Unbekannter Befehl.");
        }
    }

    private static Long channel(SlashCommandInteractionEvent event, Long current, boolean enabled) {
        if (event.getOption("channel") != null) {
            return event.getOption("channel").getAsChannel().getIdLong();
        }
        return current == null && enabled ? Long.valueOf(event.getChannel().getIdLong()) : current;
    }

    static String describe(WelcomeSettings settings) {
        String roles = settings.roleIds().isEmpty() ? "keine"
                : settings.roleIds().stream().map(id -> "<@&" + id + ">").collect(Collectors.joining(", "));
        return "**Begrüßung**\n"
                + "• Im Kanal: " + state(settings.enabled(), settings.channelId()) + "\n"
                + "• Direktnachricht: " + (settings.dmEnabled() ? "an" : "aus") + "\n"
                + "• Abschied: " + state(settings.leaveEnabled(), settings.leaveChannelId()) + "\n"
                + "• Automatische Rollen: " + roles + "\n\n"
                + "-# Texte und Rollen änderst du im Dashboard, siehe `/dashboard`.";
    }

    private static String state(boolean enabled, Long channelId) {
        return enabled ? "an in <#" + channelId + ">" : "aus";
    }
}
