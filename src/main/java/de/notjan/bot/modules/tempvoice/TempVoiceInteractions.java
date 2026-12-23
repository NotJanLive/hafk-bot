package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.util.Brand;
import de.notjan.bot.util.Replies;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

final class TempVoiceInteractions {

    private static final Logger LOG = LoggerFactory.getLogger(TempVoiceInteractions.class);

    private TempVoiceInteractions() {
    }

    static void async(IReplyCallback event, Runnable action) {
        Thread.ofVirtual().start(() -> {
            try {
                action.run();
            } catch (UserFacingException e) {
                Replies.error(event, String.join("\n", e.errors()));
            } catch (RuntimeException e) {
                LOG.error("Temp voice interaction failed in guild {}", event.getGuild() == null ? "-" : event.getGuild().getId(), e);
                Replies.error(event, "Da ist etwas schiefgelaufen. Bitte versuche es erneut.");
            }
        });
    }

    static void finish(IReplyCallback event, String message) {
        event.getHook().editOriginalEmbeds(new EmbedBuilder().setColor(Brand.PRIMARY).setDescription(message).build())
                .setComponents(List.of())
                .queue(null, error -> LOG.debug("Could not update temp voice reply", error));
    }

    static void delete(IReplyCallback event, TempVoiceService service, long channelId) {
        service.requireControl(event.getMember(), service.require(event.getGuild(), channelId));
        event.getHook().sendMessageEmbeds(new EmbedBuilder().setColor(Brand.PRIMARY).setDescription("Der Kanal wird gelöscht.").build())
                .setEphemeral(true).complete();
        service.delete(event.getMember(), channelId);
    }

    static String muteText(String mention, boolean muted) {
        return muted ? mention + " ist jetzt stumm. Das gilt nur in diesem Kanal." : mention + " kann wieder sprechen.";
    }

    static String limitText(int limit) {
        return limit == 0 ? "Der Kanal hat jetzt kein Platzlimit mehr." : "Im Kanal ist jetzt Platz für **" + limit + "**.";
    }

    static String inviteText(TempVoiceService.Invited invited) {
        String people = invited.added() == 1 ? "Die Person kann" : "Die " + invited.added() + " Personen können";
        return people + " jetzt jederzeit beitreten. " + switch (invited.notified()) {
            case 0 -> "Eine Direktnachricht wurde nicht verschickt.";
            case 1 -> "Eine Einladung ging per Direktnachricht raus.";
            default -> invited.notified() + " Einladungen gingen per Direktnachricht raus.";
        };
    }

    static int parseLimit(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            throw new UserFacingException("Das Limit muss eine Zahl zwischen 0 und " + TempVoiceService.MAX_USER_LIMIT + " sein.");
        }
    }
}
