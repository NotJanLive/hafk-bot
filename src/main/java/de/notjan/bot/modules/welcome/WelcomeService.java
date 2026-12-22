package de.notjan.bot.modules.welcome;

import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.audit.AuditLogService;
import de.notjan.bot.message.MessagePayload;
import de.notjan.bot.message.MessagePayload.Embed;
import de.notjan.bot.message.MessagePayload.Field;
import de.notjan.bot.message.MessagePayload.Footer;
import de.notjan.bot.message.MessagePayload.Media;
import de.notjan.bot.message.PayloadRenderer;
import de.notjan.bot.message.PayloadValidator;
import de.notjan.bot.reset.ResettableData;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

public final class WelcomeService {

    private static final Logger LOG = LoggerFactory.getLogger(WelcomeService.class);

    static final String MODULE = "welcome";
    static final int MAX_ROLES = 10;

    private final WelcomeRepository repository;
    private final AuditLogService audit;

    public WelcomeService(WelcomeRepository repository, AuditLogService audit) {
        this.repository = repository;
        this.audit = audit;
    }

    WelcomeSettings settings(long guildId) {
        return repository.find(guildId);
    }

    WelcomeSettings save(Guild guild, long userId, Source source, WelcomeSettings draft) {
        List<String> errors = new ArrayList<>();
        if (draft.enabled()) {
            requireChannel(guild, draft.channelId(), "Begrüßungskanal", errors);
            requirePayload(draft.payload(), "Begrüßungsnachricht", errors);
        } else {
            optionalChannel(guild, draft.channelId(), "Begrüßungskanal", errors);
            optionalPayload(draft.payload(), "Begrüßungsnachricht", errors);
        }
        if (draft.dmEnabled()) {
            requirePayload(draft.dmPayload(), "Direktnachricht", errors);
        } else {
            optionalPayload(draft.dmPayload(), "Direktnachricht", errors);
        }
        if (draft.leaveEnabled()) {
            requireChannel(guild, draft.leaveChannelId(), "Abschiedskanal", errors);
            requirePayload(draft.leavePayload(), "Abschiedsnachricht", errors);
        } else {
            optionalChannel(guild, draft.leaveChannelId(), "Abschiedskanal", errors);
            optionalPayload(draft.leavePayload(), "Abschiedsnachricht", errors);
        }
        if (draft.roleIds().size() > MAX_ROLES) {
            errors.add("Es können höchstens " + MAX_ROLES + " Rollen automatisch vergeben werden.");
        }
        for (long roleId : draft.roleIds()) {
            Role role = guild.getRoleById(roleId);
            if (role == null) {
                errors.add("Die Rolle " + roleId + " existiert nicht.");
            } else if (role.isPublicRole() || role.isManaged()) {
                errors.add("Die Rolle " + role.getName() + " kann nicht vergeben werden.");
            } else if (!guild.getSelfMember().canInteract(role)) {
                errors.add("Die Rolle " + role.getName() + " steht über der Bot-Rolle und kann nicht vergeben werden.");
            }
        }
        if (!errors.isEmpty()) {
            throw new UserFacingException(errors);
        }
        WelcomeSettings saved = new WelcomeSettings(guild.getIdLong(), draft.enabled(), draft.channelId(), draft.payload(), draft.dmEnabled(),
                draft.dmPayload(), draft.leaveEnabled(), draft.leaveChannelId(), draft.leavePayload(), draft.ignoreBots(), draft.roleIds());
        repository.save(saved);
        audit.record(guild, userId, source, "welcome.settings", "Begrüßung geändert"
                + (draft.enabled() && draft.channelId() != null ? " · Kanal <#" + draft.channelId() + ">" : draft.enabled() ? "" : " · Begrüßung aus"),
                Map.of());
        return repository.find(guild.getIdLong());
    }

    void sendTest(Guild guild, Member member, WelcomeSettings draft, String kind) {
        switch (kind) {
            case "join" -> {
                requireReady(draft.channelId(), draft.payload());
                send(guild, draft.channelId(), fill(draft.payload(), guild, member.getUser()));
            }
            case "leave" -> {
                requireReady(draft.leaveChannelId(), draft.leavePayload());
                send(guild, draft.leaveChannelId(), fill(draft.leavePayload(), guild, member.getUser()));
            }
            case "dm" -> {
                if (draft.dmPayload() == null) {
                    throw new UserFacingException("Die Direktnachricht ist noch leer.");
                }
                PayloadValidator.require(sample(draft.dmPayload()));
                try {
                    member.getUser().openPrivateChannel()
                            .flatMap(channel -> channel.sendMessage(PayloadRenderer.create(fill(draft.dmPayload(), guild, member.getUser()), List.of())))
                            .complete();
                } catch (RuntimeException e) {
                    throw new UserFacingException("Die Direktnachricht konnte nicht zugestellt werden. Erlaubst du DMs von Server-Mitgliedern?");
                }
            }
            default -> throw new UserFacingException("Unbekannte Testnachricht.");
        }
    }

    void onJoin(Member member) {
        Guild guild = member.getGuild();
        WelcomeSettings settings = repository.find(guild.getIdLong());
        if (settings.ignoreBots() && member.getUser().isBot()) {
            return;
        }
        if (!settings.roleIds().isEmpty()) {
            List<Role> roles = settings.roleIds().stream().map(guild::getRoleById)
                    .filter(role -> role != null && guild.getSelfMember().canInteract(role)).toList();
            if (!roles.isEmpty()) {
                guild.modifyMemberRoles(member, roles, List.of()).reason("Automatische Rolle für neue Mitglieder")
                        .queue(null, error -> LOG.warn("Could not assign welcome roles in guild {}", guild.getId(), error));
            }
        }
        if (settings.enabled() && settings.channelId() != null && settings.payload() != null) {
            try {
                send(guild, settings.channelId(), fill(settings.payload(), guild, member.getUser()));
            } catch (RuntimeException e) {
                LOG.warn("Could not send welcome message in guild {}", guild.getId(), e);
            }
        }
        if (settings.dmEnabled() && settings.dmPayload() != null && !member.getUser().isBot()) {
            member.getUser().openPrivateChannel()
                    .flatMap(channel -> channel.sendMessage(PayloadRenderer.create(fill(settings.dmPayload(), guild, member.getUser()), List.of())))
                    .queue(null, error -> LOG.debug("Could not DM welcome message to {}", member.getId(), error));
        }
    }

    void onLeave(Guild guild, User user) {
        WelcomeSettings settings = repository.find(guild.getIdLong());
        if (!settings.leaveEnabled() || settings.leaveChannelId() == null || settings.leavePayload() == null
                || (settings.ignoreBots() && user.isBot())) {
            return;
        }
        try {
            send(guild, settings.leaveChannelId(), fill(settings.leavePayload(), guild, user));
        } catch (RuntimeException e) {
            LOG.warn("Could not send leave message in guild {}", guild.getId(), e);
        }
    }

    List<ResettableData> resettableData() {
        return List.of(ResettableData.of("welcome.settings", "Begrüßung", "Begrüßungs- und Abschiedsnachrichten sowie automatische Rollen",
                repository::count, repository::delete));
    }

    static MessagePayload fill(MessagePayload payload, Guild guild, User user) {
        return fill(payload, Map.of(
                "{user}", user.getAsMention(),
                "{user.name}", user.getEffectiveName(),
                "{user.tag}", user.getName(),
                "{user.id}", user.getId(),
                "{user.avatar}", user.getEffectiveAvatarUrl(),
                "{server}", guild.getName(),
                "{server.icon}", guild.getIconUrl() == null ? "" : guild.getIconUrl(),
                "{membercount}", String.valueOf(guild.getMemberCount())));
    }

    static MessagePayload sample(MessagePayload payload) {
        return fill(payload, Map.of(
                "{user}", "<@100000000000000000>",
                "{user.name}", "Beispielname mit 32 Zeichen ....",
                "{user.tag}", "beispielname_mit_32_zeichen_....",
                "{user.id}", "100000000000000000",
                "{user.avatar}", "https://cdn.discordapp.com/embed/avatars/0.png",
                "{server}", "Beispielserver mit hundert Zeichen".repeat(3),
                "{server.icon}", "https://cdn.discordapp.com/embed/avatars/0.png",
                "{membercount}", "100000"));
    }

    static MessagePayload fill(MessagePayload payload, Map<String, String> values) {
        UnaryOperator<String> text = value -> {
            if (value == null) {
                return null;
            }
            String result = value;
            for (var entry : values.entrySet()) {
                result = result.replace(entry.getKey(), entry.getValue());
            }
            return result;
        };
        UnaryOperator<String> url = value -> {
            String filled = text.apply(value);
            return filled == null || filled.isBlank() ? null : filled;
        };
        List<Embed> embeds = payload.embeds().stream().map(embed -> new Embed(
                text.apply(embed.title()),
                text.apply(embed.description()),
                url.apply(embed.url()),
                embed.color(),
                embed.timestamp(),
                embed.author() == null ? null : new MessagePayload.Author(text.apply(embed.author().name()), url.apply(embed.author().url()),
                        url.apply(embed.author().iconUrl())),
                embed.footer() == null ? null : new Footer(text.apply(embed.footer().text()), url.apply(embed.footer().iconUrl())),
                media(embed.thumbnail(), url),
                media(embed.image(), url),
                embed.fields().stream().map(field -> new Field(text.apply(field.name()), text.apply(field.value()), field.inline())).toList()))
                .toList();
        return new MessagePayload(text.apply(payload.content()), embeds);
    }

    private static Media media(Media media, UnaryOperator<String> url) {
        if (media == null) {
            return null;
        }
        String value = url.apply(media.url());
        return value == null ? null : new Media(value);
    }

    private static void send(Guild guild, long channelId, MessagePayload payload) {
        GuildMessageChannel channel = guild.getChannelById(GuildMessageChannel.class, channelId);
        if (channel == null) {
            throw new UserFacingException("Der Kanal existiert nicht mehr.");
        }
        if (!guild.getSelfMember().hasPermission(channel, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_EMBED_LINKS)) {
            throw new UserFacingException("Der Bot darf in #" + channel.getName() + " keine Nachrichten mit Embeds senden.");
        }
        channel.sendMessage(PayloadRenderer.create(payload, List.of())).complete();
    }

    private static void requireReady(Long channelId, MessagePayload payload) {
        if (channelId == null) {
            throw new UserFacingException("Wähle zuerst einen Kanal.");
        }
        if (payload == null) {
            throw new UserFacingException("Die Nachricht ist noch leer.");
        }
        PayloadValidator.require(sample(payload));
    }

    private static void requireChannel(Guild guild, Long channelId, String label, List<String> errors) {
        if (channelId == null) {
            errors.add(label + ": Bitte wähle einen Kanal.");
            return;
        }
        optionalChannel(guild, channelId, label, errors);
    }

    private static void optionalChannel(Guild guild, Long channelId, String label, List<String> errors) {
        if (channelId != null && guild.getChannelById(GuildMessageChannel.class, channelId) == null) {
            errors.add(label + ": Der Kanal existiert nicht oder ist kein Textkanal.");
        }
    }

    private static void requirePayload(MessagePayload payload, String label, List<String> errors) {
        if (payload == null) {
            errors.add(label + ": Die Nachricht ist leer.");
            return;
        }
        optionalPayload(payload, label, errors);
    }

    private static void optionalPayload(MessagePayload payload, String label, List<String> errors) {
        if (payload != null) {
            PayloadValidator.validate(sample(payload)).forEach(error -> errors.add(label + ": " + error));
        }
    }
}
