package io.github.brainage04.simpletwitchchat.util.feedback;

import net.minecraft.ChatFormatting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;

public final class FeedbackUtils {
    private FeedbackUtils() {}

    public static void sendMessage(
            final LocalPlayer player, final String message, final EnumMessageType messageType) {
        sendMessage(player, Component.literal(message), messageType);
    }

    public static void sendMessage(
            final LocalPlayer player,
            final MutableComponent message,
            final EnumMessageType messageType) {
        final MutableComponent styled =
                switch (messageType) {
                    case INFO -> message.withStyle(ChatFormatting.YELLOW);
                    case ERROR -> message.withStyle(ChatFormatting.RED);
                    case SUCCESS -> message.withStyle(ChatFormatting.GREEN);
                };
        player.sendSystemMessage(styled);
        player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1, 1);
    }
}
