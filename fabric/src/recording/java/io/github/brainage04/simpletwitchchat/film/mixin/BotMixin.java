package io.github.brainage04.simpletwitchchat.film.mixin;

import com.github.twitch4j.chat.TwitchChat;
import com.github.twitch4j.chat.TwitchChatBuilder;
import io.github.brainage04.minecraftmodconventions.GameTestRecorderEnvironment;
import io.github.brainage04.simpletwitchchat.film.TwitchStandIn;
import io.github.brainage04.simpletwitchchat.twitch.Bot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Points the mod at the film's Twitch, so that no film needs an account. */
@Mixin(value = Bot.class, remap = false)
public abstract class BotMixin {
    @ModifyArg(
            method =
                    "<init>(Ljava/util/concurrent/ScheduledThreadPoolExecutor;Lcom/github/philippheuer/credentialmanager/authcontroller/DeviceFlowController;Ljava/util/function/BiFunction;Ljava/util/function/Function;Ljava/util/function/Function;Ljava/util/function/BiConsumer;Ljava/util/function/Consumer;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lio/github/brainage04/simpletwitchchat/twitch/TwitchLogin;<init>(Ljava/lang/String;Ljava/lang/String;)V"),
            index = 1)
    private String init$login(final String official) {
        return GameTestRecorderEnvironment.isFilm() ? TwitchStandIn.get().loginUrl() : official;
    }

    @Redirect(
            method = "createClient",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/github/twitch4j/chat/TwitchChatBuilder;build()Lcom/github/twitch4j/chat/TwitchChat;"))
    private TwitchChat createClient$chat(final TwitchChatBuilder builder) {
        return GameTestRecorderEnvironment.isFilm()
                ? builder.withBaseUrl(TwitchStandIn.get().chatUrl()).build()
                : builder.build();
    }
}
