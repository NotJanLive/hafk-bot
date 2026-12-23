package de.notjan.bot.modules.tempvoice;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.notjan.bot.access.AccessService;
import de.notjan.bot.access.ModuleAccess.Level;
import de.notjan.bot.audit.AuditEntry.Source;
import de.notjan.bot.audit.AuditLogService;
import de.notjan.bot.message.BotChannelRepository;
import de.notjan.bot.modules.tempvoice.TempVoice.Channel;
import de.notjan.bot.modules.tempvoice.TempVoice.Hub;
import de.notjan.bot.modules.tempvoice.TempVoice.HubDraft;
import de.notjan.bot.modules.tempvoice.TempVoice.Mute;
import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import de.notjan.bot.modules.tempvoice.TempVoice.Profile;
import de.notjan.bot.modules.tempvoice.TempVoicePermissions.Access;
import de.notjan.bot.modules.tempvoice.TempVoicePermissions.Overwrite;
import de.notjan.bot.reset.ResettableData;
import de.notjan.bot.util.UserFacingException;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.ISnowflake;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;
import net.dv8tion.jda.api.requests.ErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

public final class TempVoiceService {

    record Invited(int added, int notified) {
    }

    private record MemberKey(long guildId, long userId) {
    }

    private record MuteKey(long guildId, long userId) {
    }

    private record InviteKey(long channelId, long userId) {
    }

    static final String MODULE = "temp-voice";
    static final String NAMESPACE = "tempvoice";
    static final int MAX_HUBS = 10;
    static final int MAX_ACCESS = 50;
    static final int MAX_USER_LIMIT = 99;
    static final int MIN_BITRATE = 8;
    static final String DEFAULT_HUB_NAME = "➕ Kanal erstellen";

    private static final Logger LOG = LoggerFactory.getLogger(TempVoiceService.class);
    private static final Duration CREATE_COOLDOWN = Duration.ofSeconds(5);
    private static final Duration SWEEP_GRACE = Duration.ofSeconds(30);
    private static final int SWEEP_INTERVAL_SECONDS = 120;
    private static final int CATEGORY_LIMIT = 50;
    private static final int REQUEST_TIMEOUT_SECONDS = 10;

    private final TempVoiceRepository repository;
    private final BotChannelRepository botChannels;
    private final AuditLogService audit;
    private final AccessService access;
    private final RenameLimiter renames = new RenameLimiter();
    private final Cache<Object, ReentrantLock> locks = Caffeine.newBuilder().weakValues().build();
    private final Cache<MemberKey, Instant> created = Caffeine.newBuilder().expireAfterWrite(CREATE_COOLDOWN).build();
    private final Cache<InviteKey, Boolean> invites = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(10)).build();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("temp-voice").factory());
    private volatile JDA jda;

    public TempVoiceService(TempVoiceRepository repository, BotChannelRepository botChannels, AuditLogService audit, AccessService access) {
        this.repository = repository;
        this.botChannels = botChannels;
        this.audit = audit;
        this.access = access;
    }

    void start(JDA jda) {
        if (this.jda != null) {
            return;
        }
        this.jda = jda;
        executor.schedule(this::serveAllWaiting, 5, TimeUnit.SECONDS);
        executor.scheduleWithFixedDelay(this::sweep, 5, SWEEP_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    List<Hub> hubs(long guildId) {
        return repository.hubs(guildId);
    }

    List<Channel> channels(long guildId) {
        return repository.channels(guildId);
    }

    Hub requireHub(long guildId, long id) {
        return repository.hub(id).filter(hub -> hub.guildId() == guildId)
                .orElseThrow(() -> UserFacingException.notFound("Diesen Join-Kanal gibt es nicht (mehr)."));
    }

    Hub createHub(Guild guild, long userId, Source source, HubDraft draft) {
        return locked("hubs:" + guild.getId(), () -> {
            if (repository.countHubs(guild.getIdLong()) >= MAX_HUBS) {
                throw new UserFacingException("Es sind höchstens " + MAX_HUBS + " Join-Kanäle möglich.");
            }
            HubDraft valid = validate(guild, null, draft);
            long id = repository.insertHub(guild.getIdLong(), valid);
            audit.record(guild, userId, source, "temp-voice.hub.create", "Join-Kanal <#" + valid.channelId() + "> für Temp Voice eingerichtet",
                    Map.of("channelId", String.valueOf(valid.channelId())));
            Hub hub = requireHub(guild.getIdLong(), id);
            serveWaiting(guild, hub);
            return hub;
        });
    }

    Hub updateHub(Guild guild, long userId, Source source, long id, HubDraft draft) {
        return locked("hubs:" + guild.getId(), () -> {
            requireHub(guild.getIdLong(), id);
            HubDraft valid = validate(guild, id, draft);
            repository.updateHub(id, valid);
            audit.record(guild, userId, source, "temp-voice.hub.update", "Join-Kanal <#" + valid.channelId() + "> für Temp Voice geändert",
                    Map.of("channelId", String.valueOf(valid.channelId())));
            Hub hub = requireHub(guild.getIdLong(), id);
            serveWaiting(guild, hub);
            return hub;
        });
    }

    void deleteHub(Guild guild, long userId, Source source, long id, boolean deleteChannel) {
        Hub hub = requireHub(guild.getIdLong(), id);
        VoiceChannel channel = guild.getVoiceChannelById(hub.channelId());
        String name = channel == null ? "gelöschter Kanal" : channel.getName();
        if (deleteChannel && channel != null) {
            discord(() -> channel.delete().reason("Join-Kanal gelöscht").complete());
        }
        repository.deleteHub(id);
        audit.record(guild, userId, source, "temp-voice.hub.delete", "Join-Kanal „" + name + "“ für Temp Voice entfernt",
                Map.of("channelId", String.valueOf(hub.channelId())));
    }

    Hub setup(Guild guild, long userId, String name, Category category) {
        requireBotPermissions(guild);
        if (repository.countHubs(guild.getIdLong()) >= MAX_HUBS) {
            throw new UserFacingException("Es sind höchstens " + MAX_HUBS + " Join-Kanäle möglich.");
        }
        String channelName = name == null || name.isBlank() ? DEFAULT_HUB_NAME : TempVoiceNames.clean(name);
        VoiceChannel channel = discord(() -> guild.createVoiceChannel(channelName, category).reason("Join-Kanal für Temp Voice").complete());
        botChannels.insert(guild.getIdLong(), channel.getIdLong(), MODULE, TempVoiceNames.clean("Join-Kanal · " + channelName));
        try {
            return createHub(guild, userId, Source.DISCORD, defaults(channel.getIdLong()));
        } catch (RuntimeException e) {
            channel.delete().reason("Einrichtung fehlgeschlagen").queue(null, error -> LOG.warn("Could not remove unused hub channel", error));
            throw e;
        }
    }

    static HubDraft defaults(Long channelId) {
        return new HubDraft(channelId, null, TempVoiceNames.DEFAULT_PATTERN, 0, Privacy.PUBLIC, null, true, true);
    }

    static int maxBitrate(Guild guild) {
        return guild.getMaxBitrate() / 1000;
    }

    private HubDraft validate(Guild guild, Long hubId, HubDraft draft) {
        requireBotPermissions(guild);
        List<String> errors = new ArrayList<>();
        VoiceChannel channel = draft.channelId() == null ? null : guild.getVoiceChannelById(draft.channelId());
        if (draft.channelId() == null) {
            errors.add("Wähle einen Join-Kanal.");
        } else if (channel == null) {
            errors.add("Der Join-Kanal existiert nicht oder ist kein Sprachkanal.");
        } else {
            if (channel.equals(guild.getAfkChannel())) {
                errors.add("Der AFK-Kanal kann kein Join-Kanal sein.");
            }
            if (repository.channel(channel.getIdLong()).isPresent()) {
                errors.add("Ein temporärer Kanal kann kein Join-Kanal sein.");
            }
            if (repository.hubByChannel(channel.getIdLong()).filter(other -> hubId == null || other.id() != hubId).isPresent()) {
                errors.add("Dieser Kanal ist schon als Join-Kanal eingerichtet.");
            }
            if (!guild.getSelfMember().hasPermission(channel, Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_MOVE_OTHERS)) {
                errors.add("Der Bot braucht im Join-Kanal die Rechte „Kanal ansehen“, „Verbinden“ und „Mitglieder verschieben“.");
            }
        }
        if (draft.categoryId() != null && guild.getCategoryById(draft.categoryId()) == null) {
            errors.add("Die Kategorie existiert nicht.");
        }
        String pattern = draft.namePattern() == null ? "" : draft.namePattern().strip();
        if (pattern.isEmpty() || pattern.length() > TempVoiceNames.MAX_LENGTH) {
            errors.add("Der Kanalname muss 1 bis " + TempVoiceNames.MAX_LENGTH + " Zeichen haben.");
        }
        if (draft.userLimit() < 0 || draft.userLimit() > MAX_USER_LIMIT) {
            errors.add("Das Limit muss zwischen 0 und " + MAX_USER_LIMIT + " liegen.");
        }
        if (draft.privacy() == null) {
            errors.add("Wähle eine Sichtbarkeit.");
        }
        if (draft.bitrate() != null && (draft.bitrate() < MIN_BITRATE || draft.bitrate() > maxBitrate(guild))) {
            errors.add("Die Bitrate muss zwischen " + MIN_BITRATE + " und " + maxBitrate(guild) + " kbit/s liegen.");
        }
        if (!errors.isEmpty()) {
            throw new UserFacingException(errors);
        }
        return new HubDraft(draft.channelId(), draft.categoryId(), pattern, draft.userLimit(), draft.privacy(), draft.bitrate(),
                draft.remember(), draft.panel());
    }

    private static void requireBotPermissions(Guild guild) {
        List<String> missing = TempVoicePermissions.missing(guild.getSelfMember());
        if (!missing.isEmpty()) {
            throw new UserFacingException("Dem Bot fehlen auf diesem Server Rechte: " + String.join(", ", missing) + ".");
        }
    }

    void onJoin(Member member, long channelId) {
        if (member.getUser().isBot()) {
            return;
        }
        Optional<Hub> hub = repository.hubByChannel(channelId);
        if (hub.isEmpty() || hub.get().guildId() != member.getGuild().getIdLong()) {
            return;
        }
        try {
            serve(member, hub.get());
        } catch (UserFacingException e) {
            LOG.warn("Could not create temp channel in guild {}: {}", member.getGuild().getId(), e.getMessage());
            notifyInHub(member, hub.get(), String.join("\n", e.errors()));
        }
    }

    void onLeave(Guild guild, long channelId) {
        repository.channel(channelId).filter(row -> row.guildId() == guild.getIdLong()).ifPresent(row -> removeIfEmpty(guild, row));
    }

    void onChannelDeleted(long channelId) {
        renames.forget(channelId);
        repository.deleteChannel(channelId);
    }

    private void serve(Member member, Hub hub) {
        Guild guild = member.getGuild();
        MemberKey key = new MemberKey(guild.getIdLong(), member.getIdLong());
        locked(key, () -> {
            if (!isIn(member, hub.channelId())) {
                return null;
            }
            VoiceChannel own = repository.channels(guild.getIdLong()).stream()
                    .filter(row -> row.ownerId() == member.getIdLong() && row.hubId() != null && row.hubId() == hub.id())
                    .map(row -> guild.getVoiceChannelById(row.channelId()))
                    .filter(channel -> channel != null && !humans(channel).isEmpty())
                    .findFirst()
                    .orElse(null);
            if (own != null) {
                discord(() -> guild.moveVoiceMember(member, own).complete());
                return null;
            }
            Instant last = created.getIfPresent(key);
            if (last != null) {
                pause(Duration.between(Instant.now(), last.plus(CREATE_COOLDOWN)));
                if (!isIn(member, hub.channelId())) {
                    return null;
                }
            }
            created.put(key, Instant.now());
            createAndMove(member, hub);
            return null;
        });
    }

    private void createAndMove(Member member, Hub hub) {
        Guild guild = member.getGuild();
        requireBotPermissions(guild);
        Profile profile = hub.remember() ? repository.profile(guild.getIdLong(), member.getIdLong())
                : Profile.empty(guild.getIdLong(), member.getIdLong());
        VoiceChannel hubChannel = guild.getVoiceChannelById(hub.channelId());
        if (hubChannel == null) {
            return;
        }
        Category category = hub.categoryId() == null ? null : guild.getCategoryById(hub.categoryId());
        Category parent = category == null ? hubChannel.getParentCategory() : category;
        if (parent != null && parent.getChannels().size() >= CATEGORY_LIMIT) {
            throw new UserFacingException("Die Kategorie „" + parent.getName() + "“ ist voll. Discord erlaubt höchstens " + CATEGORY_LIMIT + " Kanäle.");
        }
        int limit = profile.userLimit() == null ? hub.userLimit() : profile.userLimit();
        Channel row = locked("hub:" + hub.id(), () -> {
            int number = TempVoiceNames.nextNumber(repository.channels(guild.getIdLong()).stream()
                    .filter(other -> other.hubId() != null && other.hubId() == hub.id()).map(Channel::number).toList());
            Channel draft = new Channel(0, guild.getIdLong(), hub.id(), member.getIdLong(), number,
                    profile.privacy() == null ? hub.privacy() : profile.privacy(), profile.trusted(), profile.blocked(), null, Instant.now());
            String name = profile.name() == null ? defaultName(hub, member, number) : profile.name();
            Map<Long, Overwrite> overwrites = TempVoicePermissions.compute(TempVoicePermissions.read(hubChannel),
                    Permission.getRaw(guild.getSelfMember().getPermissions()), accessOf(guild, draft));
            VoiceChannel channel = discord(() -> {
                var action = guild.createVoiceChannel(name, parent).setUserlimit(limit);
                if (hub.bitrate() != null) {
                    action = action.setBitrate(Math.min(hub.bitrate(), maxBitrate(guild)) * 1000);
                }
                return TempVoicePermissions.apply(action, overwrites).reason("Temporärer Kanal von " + member.getUser().getName()).complete();
            });
            Channel inserted = new Channel(channel.getIdLong(), draft.guildId(), draft.hubId(), draft.ownerId(), number, draft.privacy(),
                    draft.trusted(), draft.blocked(), null, draft.createdAt());
            try {
                repository.insertChannel(inserted);
                botChannels.insert(guild.getIdLong(), channel.getIdLong(), MODULE,
                        TempVoiceNames.clean("Temp Voice · " + member.getUser().getName()));
            } catch (RuntimeException e) {
                channel.delete().reason("Speichern fehlgeschlagen").queue(null, error -> LOG.warn("Could not remove unsaved temp channel", error));
                throw e;
            }
            return inserted;
        });
        VoiceChannel channel = guild.getVoiceChannelById(row.channelId());
        if (channel == null) {
            repository.deleteChannel(row.channelId());
            return;
        }
        try {
            discord(() -> guild.moveVoiceMember(member, channel).complete());
        } catch (UserFacingException | IllegalStateException e) {
            LOG.debug("Member left the hub before the move", e);
            remove(guild, row, "Niemand ist beigetreten");
            return;
        }
        if (hub.panel()) {
            sendPanel(channel, row, limit);
        }
    }

    private void sendPanel(VoiceChannel channel, Channel row, int limit) {
        if (!channel.canTalk() || !channel.getGuild().getSelfMember().hasPermission(channel, Permission.MESSAGE_EMBED_LINKS)) {
            return;
        }
        channel.sendMessageEmbeds(TempVoicePanel.embed(row, limit)).setComponents(TempVoicePanel.components(row))
                .queue(message -> Thread.ofVirtual().start(() -> repository.setPanelMessage(row.channelId(), message.getIdLong())),
                        error -> LOG.debug("Could not send temp voice panel", error));
    }

    private void refreshPanel(VoiceChannel channel, Channel row, int limit) {
        repository.channel(row.channelId()).map(Channel::panelMessageId).ifPresent(messageId -> {
            try {
                channel.editMessageEmbedsById(messageId, TempVoicePanel.embed(row, limit)).setComponents(TempVoicePanel.components(row))
                        .queue(null, error -> LOG.debug("Could not refresh temp voice panel", error));
            } catch (InsufficientPermissionException e) {
                LOG.debug("Missing permission to refresh temp voice panel", e);
            }
        });
    }

    private void notifyInHub(Member member, Hub hub, String text) {
        VoiceChannel channel = member.getGuild().getVoiceChannelById(hub.channelId());
        if (channel == null || !channel.canTalk()) {
            return;
        }
        channel.sendMessage(member.getAsMention() + " Dein Kanal konnte nicht erstellt werden. " + text)
                .queue(message -> message.delete().queueAfter(30, TimeUnit.SECONDS, null, error -> LOG.debug("Notice already gone", error)),
                        error -> LOG.debug("Could not post temp voice notice", error));
    }

    private void serveWaiting(Guild guild, Hub hub) {
        VoiceChannel channel = guild.getVoiceChannelById(hub.channelId());
        if (channel != null) {
            for (Member member : humans(channel)) {
                Thread.ofVirtual().start(() -> onJoin(member, hub.channelId()));
            }
        }
    }

    private void sweep() {
        try {
            for (Channel row : repository.allChannels()) {
                Guild guild = jda.getGuildById(row.guildId());
                if (guild == null || row.createdAt().plus(SWEEP_GRACE).isAfter(Instant.now())) {
                    continue;
                }
                removeIfEmpty(guild, row);
            }
            for (Mute mute : repository.allMutes()) {
                Guild guild = jda.getGuildById(mute.guildId());
                Member member = guild == null ? null : guild.getMemberById(mute.userId());
                AudioChannel channel = member == null || member.getVoiceState() == null ? null : member.getVoiceState().getChannel();
                if (channel != null) {
                    liftMute(member, channel.getIdLong());
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("Temp voice sweep failed", e);
        }
    }

    private void serveAllWaiting() {
        try {
            for (Hub hub : repository.allHubs()) {
                Guild guild = jda.getGuildById(hub.guildId());
                if (guild != null) {
                    serveWaiting(guild, hub);
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not serve members waiting in join channels", e);
        }
    }

    private void removeIfEmpty(Guild guild, Channel row) {
        VoiceChannel channel = guild.getVoiceChannelById(row.channelId());
        if (channel == null) {
            repository.deleteChannel(row.channelId());
            botChannels.deleteByChannel(row.channelId());
        } else if (humans(channel).isEmpty()) {
            try {
                remove(guild, row, "Temporärer Kanal ist leer");
            } catch (UserFacingException e) {
                LOG.warn("Could not delete empty temp channel {} in guild {}: {}", row.channelId(), guild.getId(), e.getMessage());
            }
        }
    }

    private void remove(Guild guild, Channel row, String reason) {
        VoiceChannel channel = guild.getVoiceChannelById(row.channelId());
        if (channel != null) {
            try {
                channel.delete().reason(reason).complete();
            } catch (ErrorResponseException e) {
                if (e.getErrorResponse() != ErrorResponse.UNKNOWN_CHANNEL) {
                    throw new UserFacingException("Der Kanal konnte nicht gelöscht werden: " + e.getMeaning());
                }
            } catch (InsufficientPermissionException e) {
                throw new UserFacingException("Dem Bot fehlt das Recht „" + e.getPermission().getName() + "“, um den Kanal zu löschen.");
            }
        }
        onChannelDeleted(row.channelId());
        botChannels.deleteByChannel(row.channelId());
    }

    Channel resolve(Member member, long currentChannelId) {
        Guild guild = member.getGuild();
        AudioChannel voice = member.getVoiceState() == null ? null : member.getVoiceState().getChannel();
        Optional<Channel> found = voice == null ? Optional.empty() : repository.channel(voice.getIdLong());
        if (found.isEmpty()) {
            found = repository.channel(currentChannelId);
        }
        if (found.isEmpty()) {
            found = repository.channels(guild.getIdLong()).stream().filter(row -> row.ownerId() == member.getIdLong()).findFirst();
        }
        return found.filter(row -> row.guildId() == guild.getIdLong()).orElseThrow(() -> {
            List<Hub> hubs = repository.hubs(guild.getIdLong());
            return new UserFacingException("Du bist in keinem temporären Sprachkanal."
                    + (hubs.isEmpty() ? "" : " Betritt <#" + hubs.getFirst().channelId() + ">, um einen zu bekommen."));
        });
    }

    Channel resolveWith(Member member, Member target, long currentChannelId) {
        AudioChannel voice = target.getVoiceState() == null ? null : target.getVoiceState().getChannel();
        return (voice == null ? Optional.<Channel>empty() : repository.channel(voice.getIdLong()))
                .orElseGet(() -> resolve(member, currentChannelId));
    }

    Channel require(Guild guild, long channelId) {
        return repository.channel(channelId).filter(row -> row.guildId() == guild.getIdLong())
                .orElseThrow(() -> UserFacingException.notFound("Diesen temporären Kanal gibt es nicht mehr."));
    }

    VoiceChannel live(Guild guild, Channel row) {
        VoiceChannel channel = guild.getVoiceChannelById(row.channelId());
        if (channel == null) {
            throw UserFacingException.notFound("Diesen temporären Kanal gibt es nicht mehr.");
        }
        return channel;
    }

    boolean isManager(Member member) {
        return access.can(member.getGuild(), member.getIdLong(), MODULE, Level.EDIT);
    }

    void requireControl(Member actor, Channel row) {
        if (row.ownerId() == actor.getIdLong() || isManager(actor)) {
            return;
        }
        VoiceChannel channel = actor.getGuild().getVoiceChannelById(row.channelId());
        boolean ownerPresent = channel != null && channel.getMembers().stream().anyMatch(member -> member.getIdLong() == row.ownerId());
        throw new UserFacingException("Dieser Kanal gehört <@" + row.ownerId() + ">."
                + (ownerPresent ? "" : " Die Person ist gerade nicht hier, du kannst den Kanal mit „Übernehmen“ zu deinem machen."));
    }

    String rename(Member actor, long channelId, String requested) {
        return locked(channelId, () -> {
            Guild guild = actor.getGuild();
            Channel row = require(guild, channelId);
            requireControl(actor, row);
            VoiceChannel channel = live(guild, row);
            boolean reset = requested == null || requested.isBlank();
            String name = reset ? defaultName(guild, row) : TempVoiceNames.clean(requested);
            if (!name.equals(channel.getName())) {
                renames.blockedUntil(channelId, Instant.now()).ifPresent(until -> {
                    throw new UserFacingException("Discord erlaubt nur " + RenameLimiter.MAX_RENAMES
                            + " Umbenennungen in 10 Minuten. Wieder möglich <t:" + until.getEpochSecond() + ":R>.");
                });
                renames.record(channelId, Instant.now());
                discord(() -> channel.getManager().setName(name).timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).complete());
            }
            remember(actor, row, profile -> profile.withName(reset ? null : name));
            return name;
        });
    }

    void setLimit(Member actor, long channelId, int limit) {
        if (limit < 0 || limit > MAX_USER_LIMIT) {
            throw new UserFacingException("Das Limit muss zwischen 0 und " + MAX_USER_LIMIT + " liegen. 0 bedeutet unbegrenzt.");
        }
        locked(channelId, () -> {
            Guild guild = actor.getGuild();
            Channel row = require(guild, channelId);
            requireControl(actor, row);
            VoiceChannel channel = live(guild, row);
            discord(() -> channel.getManager().setUserLimit(limit).timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).complete());
            remember(actor, row, profile -> profile.withUserLimit(limit));
            refreshPanel(channel, row, limit);
            return null;
        });
    }

    void setPrivacy(Member actor, long channelId, Privacy privacy) {
        change(actor, channelId, row -> row.withPrivacy(privacy), profile -> profile.withPrivacy(privacy));
    }

    Invited invite(Member actor, long channelId, Collection<Member> members) {
        Channel before = require(actor.getGuild(), channelId);
        requireControl(actor, before);
        List<Member> guests = members.stream()
                .filter(member -> !member.getUser().isBot() && member.getIdLong() != before.ownerId()).distinct().toList();
        if (guests.isEmpty()) {
            throw new UserFacingException("Wähle mindestens eine andere Person aus. Bots lassen sich nicht einladen.");
        }
        Set<Long> ids = ids(guests);
        change(actor, channelId, row -> requireRoom(row.withTrusted(ids)), profile -> limited(profile, profile.withTrusted(ids)));
        int notified = 0;
        for (Member guest : guests) {
            InviteKey key = new InviteKey(channelId, guest.getIdLong());
            if (isIn(guest, channelId) || invites.getIfPresent(key) != null) {
                continue;
            }
            invites.put(key, true);
            if (sendInvite(actor, guest, channelId)) {
                notified++;
            }
        }
        return new Invited(guests.size(), notified);
    }

    private static boolean sendInvite(Member actor, Member guest, long channelId) {
        String url = "https://discord.com/channels/" + actor.getGuild().getId() + "/" + channelId;
        try {
            guest.getUser().openPrivateChannel()
                    .flatMap(channel -> channel.sendMessageEmbeds(TempVoicePanel.invite(actor, url)))
                    .timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .complete();
            return true;
        } catch (RuntimeException e) {
            LOG.debug("Could not deliver temp voice invite to {}", guest.getId(), e);
            return false;
        }
    }

    void block(Member actor, long channelId, Collection<Member> members) {
        Guild guild = actor.getGuild();
        Channel before = require(guild, channelId);
        requireControl(actor, before);
        for (Member member : members) {
            requireRemovable(actor, before, member);
        }
        Set<Long> ids = ids(members);
        change(actor, channelId, row -> requireRoom(row.withBlocked(ids)), profile -> limited(profile, profile.withBlocked(ids)));
        for (Member member : members) {
            if (isIn(member, channelId)) {
                disconnect(guild, member);
            }
        }
    }

    void unblock(Member actor, long channelId, Member target) {
        Channel row = require(actor.getGuild(), channelId);
        requireControl(actor, row);
        if (!row.blocked().contains(target.getIdLong())) {
            throw new UserFacingException(target.getAsMention() + " ist in diesem Kanal nicht gesperrt.");
        }
        removeAccess(actor, channelId, Set.of(target.getIdLong()));
    }

    void removeAccess(Member actor, long channelId, Set<Long> ids) {
        change(actor, channelId, row -> row.withoutAccess(ids), profile -> profile.withoutAccess(ids));
    }

    void kick(Member actor, long channelId, Member target) {
        Guild guild = actor.getGuild();
        Channel row = require(guild, channelId);
        requireControl(actor, row);
        requireRemovable(actor, row, target);
        if (!isIn(target, channelId)) {
            throw new UserFacingException(target.getAsMention() + " ist nicht in diesem Kanal.");
        }
        disconnect(guild, target);
    }

    void mute(Member actor, long channelId, Member target) {
        Guild guild = actor.getGuild();
        Channel row = require(guild, channelId);
        requireControl(actor, row);
        if (target.getIdLong() == row.ownerId() || target.getUser().isBot()) {
            throw new UserFacingException(target.getAsMention() + " kann hier nicht stummgeschaltet werden.");
        }
        requireRank(actor, target);
        if (!guild.getSelfMember().hasPermission(Permission.VOICE_MUTE_OTHERS)) {
            throw new UserFacingException("Dem Bot fehlt das Recht „Mitglieder stummschalten“.");
        }
        locked(new MuteKey(guild.getIdLong(), target.getIdLong()), () -> {
            if (!isIn(target, channelId)) {
                throw new UserFacingException(target.getAsMention() + " ist nicht in diesem Kanal.");
            }
            boolean known = repository.mute(guild.getIdLong(), target.getIdLong()).isPresent();
            if (isMuted(target)) {
                throw new UserFacingException(target.getAsMention() + (known ? " ist bereits stumm." : " wurde schon vom Server-Team stummgeschaltet."));
            }
            repository.saveMute(new Mute(guild.getIdLong(), target.getIdLong(), channelId));
            try {
                discord(() -> guild.mute(target, true).complete());
            } catch (RuntimeException e) {
                repository.deleteMute(guild.getIdLong(), target.getIdLong());
                throw e;
            }
            return null;
        });
    }

    void unmute(Member actor, long channelId, Member target) {
        Guild guild = actor.getGuild();
        requireControl(actor, require(guild, channelId));
        locked(new MuteKey(guild.getIdLong(), target.getIdLong()), () -> {
            if (repository.mute(guild.getIdLong(), target.getIdLong()).filter(mute -> mute.channelId() == channelId).isEmpty()) {
                throw new UserFacingException(target.getAsMention() + (isMuted(target)
                        ? " wurde vom Server-Team stummgeschaltet. Das kannst du nicht aufheben." : " ist nicht stummgeschaltet."));
            }
            if (!isIn(target, channelId)) {
                throw new UserFacingException(target.getAsMention() + " ist nicht in diesem Kanal.");
            }
            discord(() -> guild.mute(target, false).complete());
            repository.deleteMute(guild.getIdLong(), target.getIdLong());
            return null;
        });
    }

    boolean toggleMute(Member actor, long channelId, Member target) {
        boolean muted = isMuted(target);
        if (muted) {
            unmute(actor, channelId, target);
        } else {
            mute(actor, channelId, target);
        }
        return !muted;
    }

    static boolean isMuted(Member member) {
        return member.getVoiceState() != null && member.getVoiceState().isGuildMuted();
    }

    void liftMute(Member member, long currentChannelId) {
        long guildId = member.getGuild().getIdLong();
        if (repository.mute(guildId, member.getIdLong()).isEmpty()) {
            return;
        }
        locked(new MuteKey(guildId, member.getIdLong()), () -> {
            Mute mute = repository.mute(guildId, member.getIdLong()).orElse(null);
            if (mute == null) {
                return null;
            }
            boolean owner = repository.channel(currentChannelId).filter(row -> row.ownerId() == member.getIdLong()).isPresent();
            if (mute.channelId() == currentChannelId && !owner) {
                return null;
            }
            try {
                discord(() -> member.getGuild().mute(member, false).complete());
                repository.deleteMute(guildId, member.getIdLong());
            } catch (UserFacingException | IllegalStateException e) {
                LOG.debug("Could not lift temp voice mute of {} yet", member.getId(), e);
            }
            return null;
        });
    }

    void claim(Member actor, long channelId) {
        locked(channelId, () -> {
            Guild guild = actor.getGuild();
            Channel row = require(guild, channelId);
            if (row.ownerId() == actor.getIdLong()) {
                throw new UserFacingException("Der Kanal gehört dir bereits.");
            }
            if (!isIn(actor, channelId)) {
                throw new UserFacingException("Du musst im Kanal sein, um ihn zu übernehmen.");
            }
            VoiceChannel channel = live(guild, row);
            if (channel.getMembers().stream().anyMatch(member -> member.getIdLong() == row.ownerId())) {
                throw new UserFacingException("<@" + row.ownerId() + "> ist noch im Kanal und muss ihn dir übertragen.");
            }
            save(channel, row.withOwner(actor.getIdLong()));
            liftMute(actor, channelId);
            return null;
        });
    }

    void transfer(Member actor, long channelId, Member target) {
        locked(channelId, () -> {
            Guild guild = actor.getGuild();
            Channel row = require(guild, channelId);
            requireControl(actor, row);
            if (target.getUser().isBot() || target.getIdLong() == row.ownerId()) {
                throw new UserFacingException("An diese Person kannst du den Kanal nicht übertragen.");
            }
            if (!isIn(target, channelId)) {
                throw new UserFacingException(target.getAsMention() + " muss dafür im Kanal sein.");
            }
            save(live(guild, row), row.withOwner(target.getIdLong()));
            liftMute(target, channelId);
            return null;
        });
    }

    void delete(Member actor, long channelId) {
        Channel row = require(actor.getGuild(), channelId);
        requireControl(actor, row);
        delete(actor.getGuild(), actor.getIdLong(), Source.DISCORD, row);
    }

    void delete(Guild guild, long userId, Source source, Channel row) {
        VoiceChannel channel = live(guild, row);
        String name = channel.getName();
        remove(guild, row, "Gelöscht von " + userId);
        if (userId != row.ownerId()) {
            audit.record(guild, userId, source, "temp-voice.channel.delete",
                    "Temporären Kanal „" + name + "“ von <@" + row.ownerId() + "> gelöscht", Map.of("channelId", String.valueOf(row.channelId())));
        }
    }

    List<ResettableData> resettableData() {
        return List.of(
                ResettableData.of("temp-voice.hubs", "Temp Voice",
                        "Eingerichtete Join-Kanäle mit ihren Vorgaben. Bestehende temporäre Kanäle verschwinden, sobald sie leer sind.",
                        repository::countHubs, repository::deleteHubs),
                ResettableData.of("temp-voice.profiles", "Temp Voice: gemerkte Einstellungen",
                        "Namen, Limits, Sichtbarkeit, Einladungen und Sperren, die sich der Bot pro Mitglied gemerkt hat",
                        repository::countProfiles, repository::deleteProfiles));
    }

    private void change(Member actor, long channelId, UnaryOperator<Channel> update, UnaryOperator<Profile> profile) {
        locked(channelId, () -> {
            Guild guild = actor.getGuild();
            Channel row = require(guild, channelId);
            requireControl(actor, row);
            save(live(guild, row), update.apply(row));
            remember(actor, row, profile);
            return null;
        });
    }

    private void save(VoiceChannel channel, Channel updated) {
        Guild guild = channel.getGuild();
        List<Overwrite> base = baseOverwrites(guild, channel, updated);
        Member self = guild.getSelfMember();
        long grantable = Permission.getRaw(self.getPermissions()) & Permission.getRaw(self.getPermissions(channel));
        Map<Long, Overwrite> overwrites = TempVoicePermissions.compute(base, grantable, accessOf(guild, updated));
        discord(() -> {
            TempVoicePermissions.sync(channel, overwrites);
            return null;
        });
        repository.updateChannel(updated);
        refreshPanel(channel, updated, channel.getUserLimit());
    }

    private List<Overwrite> baseOverwrites(Guild guild, VoiceChannel channel, Channel row) {
        VoiceChannel hubChannel = row.hubId() == null ? null
                : repository.hub(row.hubId()).map(hub -> guild.getVoiceChannelById(hub.channelId())).orElse(null);
        if (hubChannel != null) {
            return TempVoicePermissions.read(hubChannel);
        }
        return channel.getParentCategory() == null ? List.of() : TempVoicePermissions.read(channel.getParentCategory());
    }

    private Access accessOf(Guild guild, Channel row) {
        Set<Long> known = new HashSet<>(row.trusted());
        known.addAll(row.blocked());
        List<Long> unknown = known.stream().filter(id -> guild.getMemberById(id) == null).toList();
        if (!unknown.isEmpty()) {
            Set<Long> found = new HashSet<>();
            guild.retrieveMembersByIds(false, unknown.stream().mapToLong(Long::longValue).toArray()).get()
                    .forEach(member -> found.add(member.getIdLong()));
            unknown.stream().filter(id -> !found.contains(id)).forEach(known::remove);
        }
        Set<Long> team = new HashSet<>();
        access.dashboardRoleIds(guild, MODULE, Level.EDIT).stream().filter(id -> guild.getRoleById(id) != null).forEach(team::add);
        return new Access(guild.getPublicRole().getIdLong(), guild.getSelfMember().getIdLong(), row.ownerId(), row.privacy(),
                intersect(row.trusted(), known), intersect(row.blocked(), known), team);
    }

    private void requireRemovable(Member actor, Channel row, Member target) {
        if (target.getIdLong() == row.ownerId()) {
            throw new UserFacingException("Der Kanal gehört " + target.getAsMention() + ".");
        }
        if (target.equals(target.getGuild().getSelfMember())) {
            throw new UserFacingException("Mich kannst du nicht ausschließen.");
        }
        requireRank(actor, target);
    }

    private void requireRank(Member actor, Member target) {
        if (!rank(actor).mayActOn(rank(target))) {
            throw new UserFacingException(target.getAsMention() + " steht im Rang über dir. Das geht nur bei Personen mit gleichem oder niedrigerem Rang.");
        }
    }

    private TempVoiceRank rank(Member member) {
        return TempVoiceRank.of(access.check(member.getGuild(), member.getIdLong()).orElse(null), isManager(member));
    }

    private static Channel requireRoom(Channel row) {
        if (row.trusted().size() > MAX_ACCESS || row.blocked().size() > MAX_ACCESS) {
            throw new UserFacingException("Pro Kanal sind höchstens " + MAX_ACCESS + " Einladungen und " + MAX_ACCESS
                    + " Sperren möglich. Entferne zuerst jemanden.");
        }
        return row;
    }

    private static Profile limited(Profile current, Profile next) {
        return next.trusted().size() > MAX_ACCESS || next.blocked().size() > MAX_ACCESS ? current : next;
    }

    private void remember(Member actor, Channel row, UnaryOperator<Profile> update) {
        if (actor.getIdLong() != row.ownerId() || row.hubId() == null
                || !repository.hub(row.hubId()).map(Hub::remember).orElse(false)) {
            return;
        }
        locked(new MemberKey(row.guildId(), row.ownerId()), () -> {
            repository.saveProfile(update.apply(repository.profile(row.guildId(), row.ownerId())));
            return null;
        });
    }

    private String defaultName(Guild guild, Channel row) {
        Hub hub = row.hubId() == null ? null : repository.hub(row.hubId()).orElse(null);
        Member owner = guild.getMemberById(row.ownerId());
        if (hub == null || owner == null) {
            throw new UserFacingException("Gib einen Namen an.");
        }
        return defaultName(hub, owner, row.number());
    }

    private static String defaultName(Hub hub, Member member, int number) {
        return TempVoiceNames.render(hub.namePattern(), member.getEffectiveName(), member.getUser().getName(), number);
    }

    private static void disconnect(Guild guild, Member member) {
        discord(() -> guild.kickVoiceMember(member).complete());
    }

    static List<Member> humans(AudioChannel channel) {
        return channel.getMembers().stream().filter(member -> !member.getUser().isBot()).toList();
    }

    private static boolean isIn(Member member, long channelId) {
        GuildChannel channel = member.getVoiceState() == null ? null : member.getVoiceState().getChannel();
        return channel != null && channel.getIdLong() == channelId;
    }

    private static Set<Long> ids(Collection<Member> members) {
        Set<Long> result = new HashSet<>();
        members.stream().map(ISnowflake::getIdLong).forEach(result::add);
        return result;
    }

    private static Set<Long> intersect(Set<Long> first, Set<Long> second) {
        Set<Long> result = new HashSet<>(first);
        result.retainAll(second);
        return result;
    }

    private static void pause(Duration duration) {
        if (duration.isPositive()) {
            try {
                Thread.sleep(duration);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private <T> T locked(Object key, Supplier<T> action) {
        ReentrantLock lock = locks.get(key, ignored -> new ReentrantLock());
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    private static <T> T discord(Supplier<T> action) {
        try {
            return action.get();
        } catch (InsufficientPermissionException e) {
            throw new UserFacingException("Dem Bot fehlt das Recht „" + e.getPermission().getName() + "“.");
        } catch (ErrorResponseException e) {
            throw new UserFacingException("Discord hat die Änderung abgelehnt: " + e.getMeaning());
        } catch (RuntimeException e) {
            if (e.getCause() instanceof TimeoutException) {
                throw new UserFacingException("Discord bremst den Bot gerade aus. Versuche es in ein paar Minuten noch einmal.");
            }
            throw e;
        }
    }
}
