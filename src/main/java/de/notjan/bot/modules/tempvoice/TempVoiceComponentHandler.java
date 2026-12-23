package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.core.component.ComponentHandler;
import de.notjan.bot.core.component.ComponentId;
import de.notjan.bot.modules.tempvoice.TempVoice.Channel;
import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import de.notjan.bot.util.Brand;
import de.notjan.bot.util.Replies;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.actionrow.ActionRowChildComponent;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.selections.EntitySelectMenu;
import net.dv8tion.jda.api.components.selections.EntitySelectMenu.SelectTarget;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;
import net.dv8tion.jda.api.modals.Modal;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class TempVoiceComponentHandler implements ComponentHandler {

    private static final int MAX_OPTIONS = 25;
    private static final int MAX_SELECTED = 10;

    private final TempVoiceService service;

    TempVoiceComponentHandler(TempVoiceService service) {
        this.service = service;
    }

    @Override
    public String namespace() {
        return TempVoiceService.NAMESPACE;
    }

    @Override
    public void onButton(ButtonInteractionEvent event, ComponentId id) {
        long channelId = id.longArg(0);
        switch (id.action()) {
            case "rename" -> event.replyModal(renameModal(channelId)).queue();
            case "limit" -> event.replyModal(limitModal(channelId)).queue();
            default -> {
                event.deferReply(true).queue();
                TempVoiceInteractions.async(event, () -> reply(event, id.action(), channelId));
            }
        }
    }

    private void reply(ButtonInteractionEvent event, String action, long channelId) {
        Member member = event.getMember();
        Guild guild = event.getGuild();
        if ("claim".equals(action)) {
            service.claim(member, channelId);
            Replies.success(event, "Der Kanal gehört jetzt dir.");
            return;
        }
        Channel row = service.require(guild, channelId);
        service.requireControl(member, row);
        switch (action) {
            case "invite" -> send(event, "**Wen möchtest du einladen?**\nEingeladene kommen auch in gesperrte und versteckte Kanäle "
                    + "und erhalten einen Link per Direktnachricht.", people("invite-pick", channelId, "Personen auswählen"));
            case "block" -> send(event, "**Wen möchtest du sperren?**\nGesperrte Personen fliegen raus und können nicht mehr beitreten.",
                    people("block-pick", channelId, "Personen auswählen"));
            case "kick" -> send(event, "**Wen möchtest du rauswerfen?**\nDie Person kann wieder beitreten, solange du sie nicht sperrst.",
                    present("kick-pick", row, guild, member));
            case "mute" -> send(event, "**Wen möchtest du stummschalten?**\nDas gilt nur in diesem Kanal. "
                    + "Wähle eine stumme Person erneut aus, um es aufzuheben.", present("mute-pick", row, guild, member));
            case "transfer" -> send(event, "**Wem möchtest du den Kanal übertragen?**", present("transfer-pick", row, guild, null));
            case "access" -> showAccess(event, row, guild);
            case "delete" -> TempVoiceInteractions.delete(event, service, channelId);
            default -> Replies.error(event, "Unbekannte Aktion.");
        }
    }

    @Override
    public void onEntitySelect(EntitySelectInteractionEvent event, ComponentId id) {
        event.deferEdit().queue();
        List<Member> members = event.getMentions().getMembers();
        long channelId = id.longArg(0);
        TempVoiceInteractions.async(event, () -> {
            if (members.isEmpty()) {
                throw new UserFacingException("Diese Person ist nicht auf dem Server.");
            }
            switch (id.action()) {
                case "invite-pick" -> TempVoiceInteractions.finish(event,
                        TempVoiceInteractions.inviteText(service.invite(event.getMember(), channelId, members)));
                case "block-pick" -> {
                    service.block(event.getMember(), channelId, members);
                    TempVoiceInteractions.finish(event, "Gesperrt: " + mentions(members));
                }
                default -> Replies.error(event, "Unbekannte Aktion.");
            }
        });
    }

    @Override
    public void onStringSelect(StringSelectInteractionEvent event, ComponentId id) {
        long channelId = id.longArg(0);
        Member member = event.getMember();
        event.deferEdit().queue();
        TempVoiceInteractions.async(event, () -> {
            switch (id.action()) {
                case "privacy" -> {
                    Privacy privacy = Privacy.valueOf(event.getValues().getFirst());
                    service.setPrivacy(member, channelId, privacy);
                    Replies.success(event, "Der Kanal ist jetzt **" + privacy.label().toLowerCase() + "**. " + privacy.description() + ".");
                }
                case "kick-pick" -> {
                    Member target = target(event);
                    service.kick(member, channelId, target);
                    TempVoiceInteractions.finish(event, target.getAsMention() + " wurde aus dem Kanal geworfen.");
                }
                case "mute-pick" -> {
                    Member target = target(event);
                    boolean muted = service.toggleMute(member, channelId, target);
                    TempVoiceInteractions.finish(event, TempVoiceInteractions.muteText(target.getAsMention(), muted));
                }
                case "transfer-pick" -> {
                    Member target = target(event);
                    service.transfer(member, channelId, target);
                    TempVoiceInteractions.finish(event, "Der Kanal gehört jetzt " + target.getAsMention() + ".");
                }
                case "access-pick" -> {
                    Set<Long> ids = event.getValues().stream().map(Long::parseLong).collect(Collectors.toSet());
                    service.removeAccess(member, channelId, ids);
                    TempVoiceInteractions.finish(event, "Zurückgesetzt: "
                            + ids.stream().map(userId -> "<@" + userId + ">").collect(Collectors.joining(", ")));
                }
                default -> Replies.error(event, "Unbekannte Aktion.");
            }
        });
    }

    @Override
    public void onModal(ModalInteractionEvent event, ComponentId id) {
        event.deferReply(true).queue();
        long channelId = id.longArg(0);
        TempVoiceInteractions.async(event, () -> {
            ModalMapping mapping = event.getValue("value");
            String value = mapping == null ? "" : mapping.getAsString();
            switch (id.action()) {
                case "rename" -> Replies.success(event, "Der Kanal heißt jetzt **" + service.rename(event.getMember(), channelId, value) + "**.");
                case "limit" -> {
                    int limit = TempVoiceInteractions.parseLimit(value);
                    service.setLimit(event.getMember(), channelId, limit);
                    Replies.success(event, TempVoiceInteractions.limitText(limit));
                }
                default -> Replies.error(event, "Unbekannte Aktion.");
            }
        });
    }

    static Modal renameModal(long channelId) {
        return Modal.create(ComponentId.of(TempVoiceService.NAMESPACE, "rename", channelId).toString(), "Kanal umbenennen")
                .addComponents(Label.of("Neuer Name", "Leer lassen für den Standardnamen", TextInput.create("value", TextInputStyle.SHORT)
                        .setRequired(false)
                        .setMaxLength(TempVoiceNames.MAX_LENGTH)
                        .build()))
                .build();
    }

    static Modal limitModal(long channelId) {
        return Modal.create(ComponentId.of(TempVoiceService.NAMESPACE, "limit", channelId).toString(), "Plätze festlegen")
                .addComponents(Label.of("Anzahl der Plätze", "1 bis 99, leer oder 0 für unbegrenzt", TextInput.create("value", TextInputStyle.SHORT)
                        .setRequired(false)
                        .setMaxLength(2)
                        .build()))
                .build();
    }

    private static EntitySelectMenu people(String action, long channelId, String placeholder) {
        return EntitySelectMenu.create(ComponentId.of(TempVoiceService.NAMESPACE, action, channelId).toString(), SelectTarget.USER)
                .setPlaceholder(placeholder)
                .setRequiredRange(1, MAX_SELECTED)
                .build();
    }

    private StringSelectMenu present(String action, Channel row, Guild guild, Member exclude) {
        List<SelectOption> options = TempVoiceService.humans(service.live(guild, row)).stream()
                .filter(member -> member.getIdLong() != row.ownerId() && !member.equals(exclude))
                .limit(MAX_OPTIONS)
                .map(member -> SelectOption.of(member.getEffectiveName(), member.getId())
                        .withDescription(member.getUser().getName() + (TempVoiceService.isMuted(member) ? " · stumm" : "")))
                .toList();
        if (options.isEmpty()) {
            throw new UserFacingException("Es ist gerade niemand anderes im Kanal.");
        }
        return StringSelectMenu.create(ComponentId.of(TempVoiceService.NAMESPACE, action, row.channelId()).toString())
                .setPlaceholder("Person auswählen")
                .addOptions(options)
                .build();
    }

    private void showAccess(IReplyCallback event, Channel row, Guild guild) {
        if (row.trusted().isEmpty() && row.blocked().isEmpty()) {
            Replies.success(event, "Bisher ist niemand eingeladen oder gesperrt.");
            return;
        }
        List<SelectOption> options = new ArrayList<>();
        row.blocked().forEach(id -> options.add(accessOption(guild, id, "Gesperrt")));
        row.trusted().forEach(id -> options.add(accessOption(guild, id, "Eingeladen")));
        List<SelectOption> shown = options.stream().limit(MAX_OPTIONS).toList();
        send(event, "**Eingeladen**\n" + mentionIds(row.trusted()) + "\n\n**Gesperrt**\n" + mentionIds(row.blocked())
                        + "\n\nWähle aus, bei wem du die Einladung oder Sperre aufheben willst."
                        + (options.size() > MAX_OPTIONS ? " Alle anderen erreichst du mit `/voice reset-access`." : ""),
                StringSelectMenu.create(TempVoicePanel.id("access-pick", row))
                        .setPlaceholder("Einladung oder Sperre aufheben")
                        .setRequiredRange(1, shown.size())
                        .addOptions(shown)
                        .build());
    }

    private static SelectOption accessOption(Guild guild, long userId, String state) {
        Member member = guild.getMemberById(userId);
        return SelectOption.of(member == null ? String.valueOf(userId) : member.getEffectiveName(), String.valueOf(userId)).withDescription(state);
    }

    private static Member target(StringSelectInteractionEvent event) {
        Member member = event.getGuild().getMemberById(event.getValues().getFirst());
        if (member == null) {
            throw new UserFacingException("Diese Person ist nicht mehr im Kanal.");
        }
        return member;
    }

    private static void send(IReplyCallback event, String text, ActionRowChildComponent component) {
        event.getHook().sendMessageEmbeds(new EmbedBuilder().setColor(Brand.PRIMARY).setDescription(text).build())
                .setComponents(ActionRow.of(component)).setEphemeral(true).queue();
    }

    private static String mentions(List<Member> members) {
        return members.stream().map(Member::getAsMention).collect(Collectors.joining(", "));
    }

    private static String mentionIds(Set<Long> ids) {
        return ids.isEmpty() ? "niemand" : ids.stream().map(id -> "<@" + id + ">").collect(Collectors.joining(", "));
    }
}
