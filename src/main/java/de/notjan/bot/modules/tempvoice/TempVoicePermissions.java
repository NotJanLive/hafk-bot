package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.modules.tempvoice.TempVoice.Privacy;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.PermissionOverride;
import net.dv8tion.jda.api.entities.channel.attribute.IPermissionContainer;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.requests.restaction.ChannelAction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class TempVoicePermissions {

    record Overwrite(boolean role, long id, long allow, long deny) {
    }

    record Access(long publicRoleId, long selfId, long ownerId, Privacy privacy, Set<Long> trusted, Set<Long> blocked, Set<Long> teamRoles) {
    }

    static final Map<Permission, String> REQUIRED = required();
    static final long VIEW = Permission.VIEW_CHANNEL.getRawValue();
    static final long CONNECT = Permission.VOICE_CONNECT.getRawValue();
    static final long MANAGE_ROLES = Permission.MANAGE_ROLES.getRawValue();
    static final long PARTICIPATE = Permission.getRaw(Permission.VOICE_SPEAK, Permission.VOICE_STREAM, Permission.VOICE_USE_VAD,
            Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY);
    static final long BOT = Permission.getRaw(Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_MOVE_OTHERS,
            Permission.VOICE_MUTE_OTHERS, Permission.MANAGE_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY, Permission.MESSAGE_EMBED_LINKS);

    private TempVoicePermissions() {
    }

    private static Map<Permission, String> required() {
        Map<Permission, String> result = new LinkedHashMap<>();
        result.put(Permission.VIEW_CHANNEL, "Kanäle ansehen");
        result.put(Permission.MANAGE_CHANNEL, "Kanäle verwalten");
        result.put(Permission.MANAGE_ROLES, "Rollen verwalten");
        result.put(Permission.VOICE_CONNECT, "Verbinden");
        result.put(Permission.VOICE_SPEAK, "Sprechen");
        result.put(Permission.VOICE_MOVE_OTHERS, "Mitglieder verschieben");
        return result;
    }

    static List<String> missing(Member self) {
        return REQUIRED.entrySet().stream().filter(entry -> !self.hasPermission(entry.getKey())).map(Map.Entry::getValue).toList();
    }

    static List<Overwrite> read(IPermissionContainer channel) {
        List<Overwrite> result = new ArrayList<>();
        for (PermissionOverride override : channel.getPermissionOverrides()) {
            result.add(new Overwrite(override.isRoleOverride(), override.getIdLong(), override.getAllowedRaw(), override.getDeniedRaw()));
        }
        return result;
    }

    static Map<Long, Overwrite> compute(List<Overwrite> base, long grantable, Access access) {
        long usable = grantable & ~MANAGE_ROLES;
        long closed = switch (access.privacy()) {
            case PUBLIC -> 0;
            case LOCKED -> CONNECT;
            case HIDDEN -> CONNECT | VIEW;
        };
        Map<Long, Overwrite> result = new LinkedHashMap<>();
        for (Overwrite overwrite : base) {
            if (overwrite.id() == access.selfId()) {
                continue;
            }
            long deny = overwrite.deny() & usable;
            if (overwrite.id() == access.publicRoleId()) {
                deny &= ~PARTICIPATE;
            }
            result.put(overwrite.id(), new Overwrite(overwrite.role(), overwrite.id(), overwrite.allow() & usable & ~closed, deny));
        }
        if (closed != 0) {
            merge(result, true, access.publicRoleId(), 0, closed);
            access.teamRoles().forEach(roleId -> merge(result, true, roleId, VIEW | CONNECT, 0));
        }
        for (long userId : access.trusted()) {
            Overwrite existing = result.get(userId);
            if (existing == null || (existing.deny() & (VIEW | CONNECT)) == 0) {
                merge(result, false, userId, VIEW | CONNECT, 0);
            }
        }
        access.blocked().forEach(userId -> merge(result, false, userId, 0, CONNECT));
        merge(result, false, access.ownerId(), VIEW | CONNECT, 0);

        long used = 0;
        for (Overwrite overwrite : result.values()) {
            used |= overwrite.allow() | overwrite.deny();
        }
        result.put(access.selfId(), new Overwrite(false, access.selfId(), (BOT | used) & usable, 0));
        return result;
    }

    static ChannelAction<VoiceChannel> apply(ChannelAction<VoiceChannel> action, Map<Long, Overwrite> overwrites) {
        ChannelAction<VoiceChannel> result = action.clearPermissionOverrides();
        for (Overwrite overwrite : overwrites.values()) {
            result = overwrite.role()
                    ? result.addRolePermissionOverride(overwrite.id(), overwrite.allow(), overwrite.deny())
                    : result.addMemberPermissionOverride(overwrite.id(), overwrite.allow(), overwrite.deny());
        }
        return result;
    }

    static void sync(VoiceChannel channel, Map<Long, Overwrite> overwrites) {
        Map<Long, Overwrite> current = new LinkedHashMap<>();
        read(channel).forEach(overwrite -> current.put(overwrite.id(), overwrite));
        if (current.equals(overwrites)) {
            return;
        }
        var manager = channel.getManager();
        for (Overwrite overwrite : overwrites.values()) {
            if (overwrite.equals(current.get(overwrite.id()))) {
                continue;
            }
            manager = overwrite.role()
                    ? manager.putRolePermissionOverride(overwrite.id(), overwrite.allow(), overwrite.deny())
                    : manager.putMemberPermissionOverride(overwrite.id(), overwrite.allow(), overwrite.deny());
        }
        for (long id : current.keySet()) {
            if (!overwrites.containsKey(id)) {
                manager = manager.removePermissionOverride(id);
            }
        }
        manager.complete();
    }

    private static void merge(Map<Long, Overwrite> target, boolean role, long id, long allow, long deny) {
        Overwrite current = target.getOrDefault(id, new Overwrite(role, id, 0, 0));
        target.put(id, new Overwrite(role, id, (current.allow() | allow) & ~deny, (current.deny() | deny) & ~allow));
    }
}
