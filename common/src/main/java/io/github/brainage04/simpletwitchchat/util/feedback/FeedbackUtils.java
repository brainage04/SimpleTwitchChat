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
        MutableComponent formatted = message;
        switch (messageType) {
            case INFO -> formatted = formatted.withStyle(ChatFormatting.YELLOW);
            case ERROR -> formatted = formatted.withStyle(ChatFormatting.RED);
            case SUCCESS -> formatted = formatted.withStyle(ChatFormatting.GREEN);
        }
        player.sendSystemMessage(formatted);
        player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1, 1);
    }
}
