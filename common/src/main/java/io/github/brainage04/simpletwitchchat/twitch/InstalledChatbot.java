package io.github.brainage04.simpletwitchchat.twitch;

import io.github.brainage04.simpletwitchchat.SimpleTwitchChat;
import io.github.brainage04.simpletwitchchat.util.FeedbackUtils;
import java.net.URI;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

public class InstalledChatbot {
    // Used on the client thread only.
    private static final PendingFeedback<LocalPlayer> FEEDBACK = new PendingFeedback<>();
    private static final ChatbotSession SESSION =
            new ChatbotSession(
                    Bot::new,
                    InstalledChatbot::sendAuthorizationPrompt,
                    () ->
                            sendFeedback(
                                    "SimpleTwitchChat bot has now been authorized.",
                                    ChatFormatting.GREEN),
                    message -> {
                        SimpleTwitchChat.LOGGER.warn("{}", message);
                        sendFeedback(message, ChatFormatting.RED);
                    });

    static MutableComponent getAuthText(final URI activationUri) {
        return Component.literal(
                        "In order to send messages, you must authorize SimpleTwitchChat bot by clicking ")
                .append(
                        here(
                                new ClickEvent.OpenUrl(activationUri),
                                "Opens the URL to authorize SimpleTwitchChat bot in your default browser when clicked."))
                .append(".");
    }

    private static MutableComponent getRegenText() {
        return Component.literal("\"")
                .append(Component.literal("INCORRECT CODE!").withStyle(ChatFormatting.RED))
                .append("\"? Request a new one by clicking ")
                .append(
                        here(
                                new ClickEvent.RunCommand("/regenerateauthurl"),
                                "Runs \"/regenerateauthurl\" when clicked."))
                .append(" or with \"/regenerateauthurl\".");
    }

    private static MutableComponent here(final ClickEvent click, final String hover) {
        return Component.literal("here")
                .withStyle(
                        style ->
                                style.withClickEvent(click)
                                        .withHoverEvent(
                                                new HoverEvent.ShowText(Component.literal(hover)))
                                        .withColor(ChatFormatting.AQUA)
                                        .withUnderlined(true));
    }

    public static void initialize() {
        SESSION.initialize();
    }

    public static void onJoin() {
        final Minecraft client = Minecraft.getInstance();
        client.execute(
                () -> {
                    if (client.player != null) {
                        FEEDBACK.flush(client.player);
                    }
                });
        sendAuthorizationPrompt();
    }

    private static void sendAuthorizationPrompt() {
        if (SESSION.getActivationUri() == null) {
            return;
        }
        SimpleTwitchChat.LOGGER.info(
                "Twitch authorization link is ready; browser approval is pending.");
        final Minecraft client = Minecraft.getInstance();
        client.execute(
                () -> {
                    final LocalPlayer player = client.player;
                    final URI activationUri = SESSION.getActivationUri();
                    if (player == null || activationUri == null) {
                        return;
                    }
                    FeedbackUtils.sendMessage(
                            player,
                            getAuthText(activationUri).append("\n").append(getRegenText()),
                            ChatFormatting.WHITE);
                });
    }

    private static void sendFeedback(final String message, final ChatFormatting colour) {
        final Minecraft client = Minecraft.getInstance();
        client.execute(
                () ->
                        FEEDBACK.send(
                                client.player,
                                player ->
                                        FeedbackUtils.sendMessage(
                                                player, Component.literal(message), colour)));
    }

    public static boolean sendChatMessage(final String message) {
        return SESSION.sendChatMessage(message);
    }

    public static void close() {
        SESSION.close();
    }

    public static void regenerate() {
        SESSION.regenerate();
    }
}
