package io.github.brainage04.simpletwitchchat.neoforge;

import io.github.brainage04.simpletwitchchat.SimpleTwitchChat;
import io.github.brainage04.simpletwitchchat.command.TwitchChatCommands;
import io.github.brainage04.simpletwitchchat.twitch.InstalledChatbot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = SimpleTwitchChat.MOD_ID, dist = Dist.CLIENT)
public final class SimpleTwitchChatNeoForge {
    public SimpleTwitchChatNeoForge() {
        InstalledChatbot.initialize();
        NeoForge.EVENT_BUS.addListener(
                RegisterClientCommandsEvent.class,
                event -> TwitchChatCommands.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener(
                ClientPlayerNetworkEvent.LoggingIn.class, event -> InstalledChatbot.onJoin());
        NeoForge.EVENT_BUS.addListener(
                ClientStoppingEvent.class, event -> InstalledChatbot.close());
    }
}
