package io.github.brainage04.simpletwitchchat.util;

import net.minecraft.ChatFormatting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;

public final class FeedbackUtils {
    private static final String LABEL = "[SimpleTwitchChat] ";

    private FeedbackUtils() {}

    public static Component labelled(final MutableComponent message, final ChatFormatting colour) {
        return Component.empty()
                .append(Component.literal(LABEL).withStyle(ChatFormatting.GRAY))
                .append(message.withStyle(colour));
    }

    public static void sendMessage(
            final LocalPlayer player, final MutableComponent message, final ChatFormatting colour) {
        player.sendSystemMessage(labelled(message, colour));
        player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1, 1);
    }
}
