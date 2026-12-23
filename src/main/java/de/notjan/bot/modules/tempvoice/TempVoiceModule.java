package de.notjan.bot.modules.tempvoice;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.api.ApiContext;
import de.notjan.bot.api.ApiController;
import de.notjan.bot.core.BotModule;
import de.notjan.bot.core.command.SlashCommand;
import de.notjan.bot.core.command.UserCommand;
import de.notjan.bot.core.component.ComponentHandler;
import de.notjan.bot.reset.ResettableData;
import net.dv8tion.jda.api.requests.GatewayIntent;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

public final class TempVoiceModule implements BotModule {

    private final TempVoiceService service;
    private final AccessService access;

    public TempVoiceModule(TempVoiceService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    @Override
    public String id() {
        return TempVoiceService.MODULE;
    }

    @Override
    public Set<GatewayIntent> requiredIntents() {
        return Set.of(GatewayIntent.GUILD_VOICE_STATES);
    }

    @Override
    public List<SlashCommand> commands() {
        return List.of(new TempVoiceCommand(service, access));
    }

    @Override
    public List<UserCommand> userCommands() {
        return Arrays.stream(TempVoiceUserCommand.Action.values())
                .<UserCommand>map(action -> new TempVoiceUserCommand(service, action))
                .toList();
    }

    @Override
    public List<ComponentHandler> componentHandlers() {
        return List.of(new TempVoiceComponentHandler(service));
    }

    @Override
    public List<Object> eventListeners() {
        return List.of(new TempVoiceListener(service));
    }

    @Override
    public List<ApiController> apiControllers(ApiContext context) {
        return List.of(new TempVoiceController(context.guard(), service));
    }

    @Override
    public List<ResettableData> resettableData() {
        return service.resettableData();
    }
}
