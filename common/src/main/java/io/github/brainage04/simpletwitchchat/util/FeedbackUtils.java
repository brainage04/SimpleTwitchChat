package io.github.brainage04.simpletwitchchat.util;

import net.minecraft.ChatFormatting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;

public final class FeedbackUtils {
    private FeedbackUtils() {}

    public static void sendMessage(
            final LocalPlayer player, final MutableComponent message, final ChatFormatting colour) {
        player.sendSystemMessage(message.withStyle(colour));
        player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1, 1);
    }
}
