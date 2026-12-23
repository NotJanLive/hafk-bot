package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.core.command.UserCommand;
import de.notjan.bot.util.Replies;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.interaction.command.UserContextInteractionEvent;
import net.dv8tion.jda.api.interactions.DiscordLocale;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;

import java.util.List;

final class TempVoiceUserCommand implements UserCommand {

    enum Action {
        MUTE("Voice: Mute on/off", "Voice: Stumm an/aus"),
        KICK("Voice: Kick", "Voice: Rauswerfen"),
        BLOCK("Voice: Block", "Voice: Sperren"),
        UNBLOCK("Voice: Unblock", "Voice: Entsperren"),
        INVITE("Voice: Invite", "Voice: Einladen");

        private final String name;
        private final String german;

        Action(String name, String german) {
            this.name = name;
            this.german = german;
        }
    }

    private final TempVoiceService service;
    private final Action action;

    TempVoiceUserCommand(TempVoiceService service, Action action) {
        this.service = service;
        this.action = action;
    }

    @Override
    public CommandData data() {
        return Commands.user(action.name)
                .setNameLocalization(DiscordLocale.GERMAN, action.german)
                .setContexts(InteractionContextType.GUILD);
    }

    @Override
    public void execute(UserContextInteractionEvent event) {
        event.deferReply(true).queue();
        TempVoiceInteractions.async(event, () -> run(event));
    }

    private void run(UserContextInteractionEvent event) {
        Member member = event.getMember();
        Member target = event.getTargetMember();
        if (target == null) {
            throw new UserFacingException("Diese Person ist nicht auf dem Server.");
        }
        long current = event.getChannel() == null ? 0 : event.getChannel().getIdLong();
        String mention = target.getAsMention();
        Replies.success(event, switch (action) {
            case MUTE -> TempVoiceInteractions.muteText(mention, service.toggleMute(member, service.resolveWith(member, target, current).channelId(), target));
            case KICK -> {
                service.kick(member, service.resolveWith(member, target, current).channelId(), target);
                yield mention + " wurde aus dem Kanal geworfen.";
            }
            case BLOCK -> {
                service.block(member, service.resolve(member, current).channelId(), List.of(target));
                yield mention + " ist jetzt gesperrt.";
            }
            case UNBLOCK -> {
                service.unblock(member, service.resolve(member, current).channelId(), target);
                yield mention + " ist nicht mehr gesperrt.";
            }
            case INVITE -> TempVoiceInteractions.inviteText(service.invite(member, service.resolve(member, current).channelId(), List.of(target)));
        });
    }
}
