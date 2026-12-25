package io.github.brainage04.simpletwitchchat.twitch;

import io.github.brainage04.simpletwitchchat.SimpleTwitchChat;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.resources.Identifier;

/**
 * The badges that tell the streamer and the regulars from other viewers, in the order in which
 * Twitch shows them. A message names its writer's badges in the {@code badges} tag:
 * https://dev.twitch.tv/docs/chat/irc/
 */
enum EnumTwitchBadge {
    BROADCASTER("Broadcaster", "broadcaster"),
    MODERATOR("Moderator", "moderator", "lead_moderator"),
    VIP("VIP", "vip"),
    SUBSCRIBER("Subscriber", "subscriber", "founder");

    private static final EnumTwitchBadge[] VALUES = values();

    private final String title;
    private final List<String> twitchIds;

    EnumTwitchBadge(final String title, final String... twitchIds) {
        this.title = title;
        this.twitchIds = List.of(twitchIds);
    }

    /** The badges in a {@code badges} tag that this mod has an icon for. */
    static List<EnumTwitchBadge> of(final Map<String, String> tag) {
        return Arrays.stream(VALUES)
                .filter(badge -> badge.twitchIds.stream().anyMatch(tag::containsKey))
                .toList();
    }

    Identifier sprite() {
        return Identifier.fromNamespaceAndPath(
                SimpleTwitchChat.MOD_ID, "badge/" + this.twitchIds.getFirst());
    }

    Component icon() {
        return Component.object(
                        new AtlasSprite(AtlasIds.GUI, this.sprite()),
                        Component.literal("[" + this.title + "]"))
                .withStyle(
                        style ->
                                style.withHoverEvent(
                                        new HoverEvent.ShowText(Component.literal(this.title))));
    }
}
