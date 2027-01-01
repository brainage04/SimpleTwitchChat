package io.github.brainage04.simpletwitchchat.twitch;

import com.github.twitch4j.chat.events.channel.IRCMessageEvent;
import java.util.List;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.objects.AtlasSprite;

/**
 * A badge of one message with what Twitch tells about it. That is a subscriber's tier and months.
 * For other badges the {@code badge-info} tag holds nothing: https://dev.twitch.tv/docs/chat/irc/
 */
record TwitchBadge(EnumTwitchBadge kind, String label) {
    private static final String FOUNDER = "founder";
    private static final String LEAD_MODERATOR = "lead_moderator";

    static List<TwitchBadge> of(final IRCMessageEvent message) {
        return EnumTwitchBadge.of(message.getBadges()).stream()
                .map(kind -> new TwitchBadge(kind, label(kind, message)))
                .toList();
    }

    private static String label(final EnumTwitchBadge kind, final IRCMessageEvent message) {
        if (message.getBadges().containsKey(LEAD_MODERATOR) && kind == EnumTwitchBadge.MODERATOR) {
            return "Lead Moderator";
        }
        if (kind != EnumTwitchBadge.SUBSCRIBER) {
            return kind.title();
        }
        final int tier = message.getSubscriptionTier().orElse(1);
        final int months = message.getSubscriberMonths().orElse(0);
        return (tier > 1 ? "Tier " + tier + " " : "")
                + (message.getBadges().containsKey(FOUNDER) ? "Founder" : kind.title())
                + (months > 0 ? " (" + months + (months == 1 ? " month)" : " months)") : "");
    }

    Component icon() {
        return Component.object(
                        new AtlasSprite(AtlasIds.GUI, this.kind.sprite()),
                        Component.literal("[" + this.kind.title() + "]"))
                .withStyle(
                        style ->
                                style.withHoverEvent(
                                        new HoverEvent.ShowText(Component.literal(this.label))));
    }
}
