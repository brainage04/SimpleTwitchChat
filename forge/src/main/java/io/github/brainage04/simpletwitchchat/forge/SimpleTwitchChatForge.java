package io.github.brainage04.simpletwitchchat.forge;

import io.github.brainage04.simpletwitchchat.SimpleTwitchChat;
import io.github.brainage04.simpletwitchchat.command.TwitchChatCommands;
import io.github.brainage04.simpletwitchchat.twitch.InstalledChatbot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(SimpleTwitchChat.MOD_ID)
public final class SimpleTwitchChatForge {
    public SimpleTwitchChatForge() {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            InstalledChatbot.initialize();
            RegisterClientCommandsEvent.BUS.addListener(
                    event -> TwitchChatCommands.register(event.getDispatcher()));
            ClientPlayerNetworkEvent.LoggingIn.BUS.addListener(event -> InstalledChatbot.onJoin());
            GameShuttingDownEvent.BUS.addListener(event -> InstalledChatbot.close());
        }
    }
}
