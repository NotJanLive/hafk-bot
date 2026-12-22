package de.notjan.bot.modules.welcome;

import de.notjan.bot.access.AccessService;
import de.notjan.bot.api.ApiContext;
import de.notjan.bot.api.ApiController;
import de.notjan.bot.core.BotModule;
import de.notjan.bot.core.command.SlashCommand;
import de.notjan.bot.reset.ResettableData;
import net.dv8tion.jda.api.requests.GatewayIntent;

import java.util.List;
import java.util.Set;

public final class WelcomeModule implements BotModule {

    private final WelcomeService service;
    private final AccessService access;

    public WelcomeModule(WelcomeService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    @Override
    public String id() {
        return WelcomeService.MODULE;
    }

    @Override
    public Set<GatewayIntent> requiredIntents() {
        return Set.of(GatewayIntent.GUILD_MEMBERS);
    }

    @Override
    public List<SlashCommand> commands() {
        return List.of(new WelcomeCommand(service, access));
    }

    @Override
    public List<Object> eventListeners() {
        return List.of(new MemberJoinListener(service));
    }

    @Override
    public List<ApiController> apiControllers(ApiContext context) {
        return List.of(new WelcomeController(context.guard(), service));
    }

    @Override
    public List<ResettableData> resettableData() {
        return service.resettableData();
    }
}
