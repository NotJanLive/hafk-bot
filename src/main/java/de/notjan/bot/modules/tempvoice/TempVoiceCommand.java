package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.ModuleAccess.Level;
import de.notjan.bot.core.command.SlashCommand;
import de.notjan.bot.modules.tempvoice.TempVoice.Channel;
import de.notjan.bot.modules.tempvoice.TempVoice.Hub;
import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import de.notjan.bot.util.Replies;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class TempVoiceCommand implements SlashCommand {

    private static final int MAX_LISTED = 25;

    private final TempVoiceService service;
    private final AccessService access;

    TempVoiceCommand(TempVoiceService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    @Override
    public SlashCommandData data() {
        OptionData privacy = new OptionData(OptionType.STRING, "mode", "Wer den Kanal sieht und beitreten darf", true);
        for (Privacy value : Privacy.values()) {
            privacy.addChoice(value.label() + ": " + value.description(), value.name());
        }
        return Commands.slash("voice", "Deinen temporären Sprachkanal verwalten")
                .setContexts(InteractionContextType.GUILD)
                .addSubcommands(
                        new SubcommandData("panel", "Zeigt das Bedienfeld für deinen Kanal"),
                        new SubcommandData("rename", "Benennt deinen Kanal um")
                                .addOptions(new OptionData(OptionType.STRING, "name", "Neuer Name (leer: Standardname)", false)
                                        .setMaxLength(TempVoiceNames.MAX_LENGTH)),
                        new SubcommandData("limit", "Legt fest, wie viele Personen in deinen Kanal passen")
                                .addOptions(new OptionData(OptionType.INTEGER, "count", "Anzahl der Plätze, 0 für unbegrenzt", true)
                                        .setRequiredRange(0, TempVoiceService.MAX_USER_LIMIT)),
                        new SubcommandData("privacy", "Öffnet, sperrt oder versteckt deinen Kanal").addOptions(privacy),
                        new SubcommandData("invite", "Lädt jemanden ein, auch in gesperrte und versteckte Kanäle").addOptions(user()),
                        new SubcommandData("kick", "Wirft jemanden aus deinem Kanal").addOptions(user()),
                        new SubcommandData("mute", "Schaltet jemanden stumm, nur in deinem Kanal").addOptions(user()),
                        new SubcommandData("unmute", "Hebt die Stummschaltung einer Person auf").addOptions(user()),
                        new SubcommandData("block", "Wirft jemanden raus und verhindert, dass die Person wiederkommt").addOptions(user()),
                        new SubcommandData("reset-access", "Hebt die Einladung oder Sperre einer Person auf").addOptions(user()),
                        new SubcommandData("claim", "Übernimmt den Kanal, wenn der Besitzer weg ist"),
                        new SubcommandData("transfer", "Überträgt deinen Kanal an jemand anderen im Kanal").addOptions(user()),
                        new SubcommandData("delete", "Löscht deinen Kanal"),
                        new SubcommandData("list", "Zeigt alle temporären Kanäle (nur Team)"),
                        new SubcommandData("setup", "Erstellt einen Join-Kanal, der temporäre Kanäle anlegt (nur Team)")
                                .addOptions(new OptionData(OptionType.STRING, "name", "Name des Join-Kanals (Standard: "
                                                + TempVoiceService.DEFAULT_HUB_NAME + ")", false).setMaxLength(TempVoiceNames.MAX_LENGTH),
                                        new OptionData(OptionType.CHANNEL, "category", "Kategorie für den Join-Kanal und die neuen Kanäle", false)
                                                .setChannelTypes(ChannelType.CATEGORY)));
    }

    private static OptionData user() {
        return new OptionData(OptionType.USER, "user", "Die Person", true);
    }

    @Override
    public void execute(SlashCommandInteractionEvent event) {
        event.deferReply(true).queue();
        TempVoiceInteractions.async(event, () -> run(event));
    }

    private void run(SlashCommandInteractionEvent event) {
        Guild guild = event.getGuild();
        Member member = event.getMember();
        String action = event.getSubcommandName() == null ? "" : event.getSubcommandName();
        switch (action) {
            case "list" -> {
                access.require(guild, member.getIdLong(), TempVoiceService.MODULE, Level.VIEW);
                Replies.success(event, describe(guild, service.hubs(guild.getIdLong()), service.channels(guild.getIdLong())));
                return;
            }
            case "setup" -> {
                access.require(guild, member.getIdLong(), TempVoiceService.MODULE, Level.EDIT);
                Category category = event.getOption("category", null, option -> option.getAsChannel().asCategory());
                Hub hub = service.setup(guild, member.getIdLong(), event.getOption("name", null, OptionMapping::getAsString), category);
                Replies.success(event, "Fertig! Wer <#" + hub.channelId() + "> betritt, bekommt einen eigenen Sprachkanal.\n\n"
                        + "-# Namen, Limits und Sichtbarkeit stellst du im Dashboard ein, siehe `/dashboard`.");
                return;
            }
            default -> {
            }
        }
        Channel row = service.resolve(member, event.getChannel().getIdLong());
        long channelId = row.channelId();
        switch (action) {
            case "panel" -> event.getHook().sendMessageEmbeds(TempVoicePanel.embed(row, service.live(guild, row).getUserLimit()))
                    .setComponents(TempVoicePanel.components(row)).setEphemeral(true).queue();
            case "rename" -> Replies.success(event, "Der Kanal heißt jetzt **"
                    + service.rename(member, channelId, event.getOption("name", null, OptionMapping::getAsString)) + "**.");
            case "limit" -> {
                int limit = event.getOption("count", 0, OptionMapping::getAsInt);
                service.setLimit(member, channelId, limit);
                Replies.success(event, TempVoiceInteractions.limitText(limit));
            }
            case "privacy" -> {
                Privacy privacy = Privacy.valueOf(event.getOption("mode", OptionMapping::getAsString));
                service.setPrivacy(member, channelId, privacy);
                Replies.success(event, "Der Kanal ist jetzt **" + privacy.label().toLowerCase() + "**. " + privacy.description() + ".");
            }
            case "invite" -> Replies.success(event, TempVoiceInteractions.inviteText(service.invite(member, channelId, List.of(target(event)))));
            case "kick" -> {
                Member target = target(event);
                service.kick(member, channelId, target);
                Replies.success(event, target.getAsMention() + " wurde aus dem Kanal geworfen.");
            }
            case "mute" -> {
                Member target = target(event);
                service.mute(member, channelId, target);
                Replies.success(event, TempVoiceInteractions.muteText(target.getAsMention(), true));
            }
            case "unmute" -> {
                Member target = target(event);
                service.unmute(member, channelId, target);
                Replies.success(event, TempVoiceInteractions.muteText(target.getAsMention(), false));
            }
            case "block" -> {
                Member target = target(event);
                service.block(member, channelId, List.of(target));
                Replies.success(event, target.getAsMention() + " ist jetzt gesperrt.");
            }
            case "reset-access" -> {
                long userId = event.getOption("user").getAsUser().getIdLong();
                service.removeAccess(member, channelId, Set.of(userId));
                Replies.success(event, "Einladung oder Sperre von <@" + userId + "> aufgehoben.");
            }
            case "claim" -> {
                service.claim(member, channelId);
                Replies.success(event, "Der Kanal gehört jetzt dir.");
            }
            case "transfer" -> {
                Member target = target(event);
                service.transfer(member, channelId, target);
                Replies.success(event, "Der Kanal gehört jetzt " + target.getAsMention() + ".");
            }
            case "delete" -> TempVoiceInteractions.delete(event, service, channelId);
            default -> Replies.error(event, "Unbekannter Befehl.");
        }
    }

    private static Member target(SlashCommandInteractionEvent event) {
        Member member = event.getOption("user", OptionMapping::getAsMember);
        if (member == null) {
            throw new UserFacingException("Diese Person ist nicht auf dem Server.");
        }
        return member;
    }

    private static String describe(Guild guild, List<Hub> hubs, List<Channel> channels) {
        String joins = hubs.isEmpty() ? "keine, richte mit `/voice setup` einen ein"
                : hubs.stream().map(hub -> "<#" + hub.channelId() + ">").collect(Collectors.joining(", "));
        String active = channels.isEmpty() ? "Gerade gibt es keine temporären Kanäle."
                : channels.stream().limit(MAX_LISTED).map(row -> {
                    VoiceChannel channel = guild.getVoiceChannelById(row.channelId());
                    int members = channel == null ? 0 : channel.getMembers().size();
                    return "• <#" + row.channelId() + "> von <@" + row.ownerId() + "> · " + members
                            + (members == 1 ? " Person" : " Personen") + " · " + row.privacy().label();
                }).collect(Collectors.joining("\n"));
        String more = channels.size() > MAX_LISTED ? "\nund " + (channels.size() - MAX_LISTED) + " weitere" : "";
        return "**Join-Kanäle:** " + joins + "\n\n" + active + more;
    }
}
