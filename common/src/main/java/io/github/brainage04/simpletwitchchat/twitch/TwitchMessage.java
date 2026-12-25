package io.github.brainage04.simpletwitchchat.twitch;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

record TwitchMessage(List<EnumTwitchBadge> badges, String sender, String text) {
    /** A light tint of Twitch's purple. The brand purple is too dark on the chat box. */
    private static final int NAME_COLOUR = 0xBF94FF;

    Component chatLine() {
        final MutableComponent line = Component.empty();
        for (final EnumTwitchBadge badge : this.badges) {
            line.append(badge.icon()).append(" ");
        }
        return line.append(
                        Component.literal("[%s] ".formatted(this.sender)).withColor(NAME_COLOUR))
                .append(this.text);
    }
}
