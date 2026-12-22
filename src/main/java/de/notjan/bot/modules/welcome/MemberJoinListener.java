package de.notjan.bot.modules.welcome;

import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class MemberJoinListener extends ListenerAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(MemberJoinListener.class);

    private final WelcomeService service;

    MemberJoinListener(WelcomeService service) {
        this.service = service;
    }

    @Override
    public void onGuildMemberJoin(GuildMemberJoinEvent event) {
        Thread.ofVirtual().start(() -> {
            try {
                service.onJoin(event.getMember());
            } catch (RuntimeException e) {
                LOG.warn("Welcome handling failed in guild {}", event.getGuild().getId(), e);
            }
        });
    }

    @Override
    public void onGuildMemberRemove(GuildMemberRemoveEvent event) {
        Thread.ofVirtual().start(() -> {
            try {
                service.onLeave(event.getGuild(), event.getUser());
            } catch (RuntimeException e) {
                LOG.warn("Leave handling failed in guild {}", event.getGuild().getId(), e);
            }
        });
    }
}
