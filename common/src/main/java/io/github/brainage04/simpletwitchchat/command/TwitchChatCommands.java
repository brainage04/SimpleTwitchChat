package io.github.brainage04.simpletwitchchat.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.github.brainage04.simpletwitchchat.twitch.InstalledChatbot;
import io.github.brainage04.simpletwitchchat.util.FeedbackUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class TwitchChatCommands {
    private static boolean twitchIsDefault;

    private TwitchChatCommands() {}

    /** Whether plain chat messages go to Twitch instead of the Minecraft server. */
    public static boolean twitchIsDefault() {
        return twitchIsDefault;
    }

    public static <S> void register(final CommandDispatcher<S> dispatcher) {
        dispatcher.register(
                LiteralArgumentBuilder.<S>literal("regenerateauthurl")
                        .executes(TwitchChatCommands::regenerateAuthUrl));
        final LiteralCommandNode<S> twitchchat =
                dispatcher.register(
                        LiteralArgumentBuilder.<S>literal("twitchchat")
                                .executes(TwitchChatCommands::toggleDefault)
                                .then(
                                        RequiredArgumentBuilder.<S, String>argument(
                                                        "message",
                                                        StringArgumentType.greedyString())
                                                .executes(TwitchChatCommands::send)));
        // A redirect alone does not run when nothing follows the literal, so the bare /twc form
        // gets its own executes.
        dispatcher.register(
                LiteralArgumentBuilder.<S>literal("twc")
                        .executes(TwitchChatCommands::toggleDefault)
                        .redirect(twitchchat));
    }

    private static int regenerateAuthUrl(final CommandContext<?> context) {
        Minecraft.getInstance()
                .player
                .sendSystemMessage(
                        FeedbackUtils.labelled(
                                Component.literal("Restarting installed chatbot..."),
                                ChatFormatting.WHITE));
        InstalledChatbot.regenerate();
        return Command.SINGLE_SUCCESS;
    }

    private static int toggleDefault(final CommandContext<?> context) {
        twitchIsDefault = !twitchIsDefault;
        FeedbackUtils.sendMessage(
                Minecraft.getInstance().player,
                Component.literal(
                        "Chat messages will now be sent through %s chat by default."
                                .formatted(twitchIsDefault ? "Twitch" : "Minecraft")),
                ChatFormatting.YELLOW);
        return Command.SINGLE_SUCCESS;
    }

    private static int send(final CommandContext<?> context) {
        return InstalledChatbot.sendChatMessage(StringArgumentType.getString(context, "message"))
                ? Command.SINGLE_SUCCESS
                : 0;
    }
}
