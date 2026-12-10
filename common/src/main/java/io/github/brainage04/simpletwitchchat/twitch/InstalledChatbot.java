package io.github.brainage04.simpletwitchchat.twitch;

import io.github.brainage04.simpletwitchchat.SimpleTwitchChat;
import io.github.brainage04.simpletwitchchat.util.feedback.EnumMessageType;
import io.github.brainage04.simpletwitchchat.util.feedback.FeedbackUtils;
import java.net.URI;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

public class InstalledChatbot {
    // Used on the client thread only.
    private static final PendingFeedback<LocalPlayer> FEEDBACK = new PendingFeedback<>();
    private static final ChatbotSession SESSION =
            new ChatbotSession(
                    Bot::new,
                    InstalledChatbot::sendAuthorizationPrompt,
                    () ->
                            sendFeedback(
                                    "SimpleTwitchChat bot has now been authorised.",
                                    EnumMessageType.SUCCESS),
                    message -> {
                        SimpleTwitchChat.LOGGER.warn("{}", message);
                        sendFeedback(message, EnumMessageType.ERROR);
                    });

    static MutableComponent getAuthText(final URI activationUri) {
        return Component.literal(
                        "In order to send messages, you must authorise SimpleTwitchChat bot by clicking ")
                .append(
                        Component.literal("here")
                                .setStyle(
                                        Style.EMPTY
                                                .withClickEvent(
                                                        new ClickEvent.OpenUrl(activationUri))
                                                .withHoverEvent(
                                                        new HoverEvent.ShowText(
                                                                Component.literal(
                                                                        "Opens the URL to authorise SimpleTwitchChat bot in your default browser when clicked."))))
                                .withStyle(ChatFormatting.UNDERLINE))
                .append(".");
    }

    private static MutableComponent getRegenText() {
        return Component.literal("\"")
                .append(Component.literal("INCORRECT CODE!").withStyle(ChatFormatting.RED))
                .append("\"? Request a new one by clicking ")
                .append(
                        Component.literal("here")
                                .setStyle(
                                        Style.EMPTY
                                                .withClickEvent(
                                                        new ClickEvent.RunCommand(
                                                                "/regenerateauthurl"))
                                                .withHoverEvent(
                                                        new HoverEvent.ShowText(
                                                                Component.literal(
                                                                        "Runs \"/regenerateauthurl\" when clicked."))))
                                .withStyle(ChatFormatting.UNDERLINE))
                .append(" or with \"/regenerateauthurl\".");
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
                "Twitch authorisation link is ready; browser approval is pending.");
        final Minecraft client = Minecraft.getInstance();
        client.execute(
                () -> {
                    final LocalPlayer player = client.player;
                    final URI activationUri = SESSION.getActivationUri();
                    if (player == null || activationUri == null) {
                        return;
                    }
                    FeedbackUtils.sendMessage(
                            player, getAuthText(activationUri), EnumMessageType.INFO);
                    FeedbackUtils.sendMessage(player, getRegenText(), EnumMessageType.INFO);
                });
    }

    private static void sendFeedback(final String message, final EnumMessageType type) {
        final Minecraft client = Minecraft.getInstance();
        client.execute(
                () ->
                        FEEDBACK.send(
                                client.player,
                                player -> FeedbackUtils.sendMessage(player, message, type)));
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
