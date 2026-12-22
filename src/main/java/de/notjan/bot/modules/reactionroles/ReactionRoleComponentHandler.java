package de.notjan.bot.modules.reactionroles;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.ModuleAccess.Level;
import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.core.component.ComponentHandler;
import de.notjan.bot.core.component.ComponentId;
import de.notjan.bot.util.Replies;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;

import java.util.Set;
import java.util.stream.Collectors;

final class ReactionRoleComponentHandler implements ComponentHandler {

    private final ReactionRoleService service;
    private final AccessService access;

    ReactionRoleComponentHandler(ReactionRoleService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    @Override
    public String namespace() {
        return ReactionRoleService.NAMESPACE;
    }

    @Override
    public void onButton(ButtonInteractionEvent event, ComponentId id) {
        if ("keep".equals(id.action())) {
            event.deferEdit().queue();
            Replies.resolve(event, "Nichts gelöscht.");
            return;
        }
        if ("delete".equals(id.action())) {
            event.deferEdit().queue();
            long userId = event.getUser().getIdLong();
            access.require(event.getGuild(), userId, ReactionRoleService.MODULE, Level.EDIT);
            service.delete(event.getGuild(), userId, Source.DISCORD, id.longArg(0), true);
            Replies.resolve(event, "Das Panel wurde gelöscht.");
            return;
        }
        var panel = service.findByDiscordMessage(event.getMessageIdLong())
                .orElseThrow(() -> new UserFacingException("Dieses Panel ist nicht mehr aktiv."));
        event.deferReply(true).queue();
        Replies.success(event, service.toggle(event.getMember(), panel, id.longArg(0)));
    }

    @Override
    public void onStringSelect(StringSelectInteractionEvent event, ComponentId id) {
        var panel = service.findByDiscordMessage(event.getMessageIdLong())
                .orElseThrow(() -> new UserFacingException("Dieses Panel ist nicht mehr aktiv."));
        Set<Long> selected;
        try {
            selected = event.getValues().stream().map(Long::parseLong).collect(Collectors.toSet());
        } catch (NumberFormatException e) {
            throw new UserFacingException("Ungültige Auswahl.");
        }
        event.deferReply(true).queue();
        Replies.success(event, service.select(event.getMember(), panel, selected));
    }
}
