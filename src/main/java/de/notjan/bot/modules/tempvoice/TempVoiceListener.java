package de.notjan.bot.modules.tempvoice;

import net.dv8tion.jda.api.events.channel.ChannelDeleteEvent;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class TempVoiceListener extends ListenerAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(TempVoiceListener.class);

    private final TempVoiceService service;

    TempVoiceListener(TempVoiceService service) {
        this.service = service;
    }

    @Override
    public void onReady(ReadyEvent event) {
        service.start(event.getJDA());
    }

    @Override
    public void onGuildVoiceUpdate(GuildVoiceUpdateEvent event) {
        Long left = event.getChannelLeft() == null ? null : event.getChannelLeft().getIdLong();
        Long joined = event.getChannelJoined() == null ? null : event.getChannelJoined().getIdLong();
        Thread.ofVirtual().start(() -> {
            try {
                if (left != null) {
                    service.onLeave(event.getGuild(), left);
                }
                if (joined != null) {
                    service.liftMute(event.getMember(), joined);
                    service.onJoin(event.getMember(), joined);
                }
            } catch (RuntimeException e) {
                LOG.warn("Temp voice handling failed in guild {}", event.getGuild().getId(), e);
            }
        });
    }

    @Override
    public void onChannelDelete(ChannelDeleteEvent event) {
        if (event.isFromGuild() && event.getChannelType().isAudio()) {
            service.onChannelDeleted(event.getChannel().getIdLong());
        }
    }
}
