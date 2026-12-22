package io.github.brainage04.simpletwitchchat.fabric;

import io.github.brainage04.simpletwitchchat.command.TwitchChatCommands;
import io.github.brainage04.simpletwitchchat.twitch.InstalledChatbot;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

public final class SimpleTwitchChatFabric implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        InstalledChatbot.initialize();
        ClientCommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess) -> TwitchChatCommands.register(dispatcher));
        ClientPlayConnectionEvents.JOIN.register(
                (handler, sender, client) -> InstalledChatbot.onJoin());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> InstalledChatbot.close());
    }
}
