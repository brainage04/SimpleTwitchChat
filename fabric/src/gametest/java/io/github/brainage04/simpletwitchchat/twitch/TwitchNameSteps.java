package io.github.brainage04.simpletwitchchat.twitch;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.brainage04.minecraftmodconventions.ClientGameTestCommands;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;

@SuppressWarnings("UnstableApiUsage") // Fabric's client GameTest API is experimental
public final class TwitchNameSteps {
    private static final String NAME = "[riverside_live]";
    private static final String MESSAGE = NAME + " iron farm when";

    // WCAG 2.2, success criterion 1.4.3: https://www.w3.org/TR/WCAG22/#contrast-minimum
    private static final double MINIMUM_CONTRAST = 4.5;
    private static final double CONTRAST_OFFSET = 0.05;

    // Where the newest chat line is drawn: ChatComponent.java:46 and :47.
    private static final int CHAT_TEXT_X = 4;
    private static final int CHAT_BOTTOM = 40;

    private static final int BADGE_SIZE = 8;

    private TwitchNameSteps() {}

    public static void run(final ClientGameTestContext context) {
        context.getInput().lookAt(0.0F, 60.0F);
        ClientGameTestCommands.clearChat(context);
        context.runOnClient(
                client -> {
                    final Bot bot = new Bot();
                    try {
                        bot.receiveMessage(List.of(), "riverside_live", "iron farm when");
                    } finally {
                        bot.close();
                    }
                });
        ClientGameTestCommands.awaitChat(context, MESSAGE);
        context.waitTicks(2);
        final Path name = context.takeScreenshot("simpletwitchchat-name");
        ClientGameTestCommands.clearChat(context);
        context.runOnClient(
                client -> client.gui.hud.getChat().addClientSystemMessage(Component.literal(" ")));
        context.waitTicks(2);
        final Path emptyLine = context.takeScreenshot("simpletwitchchat-empty-line");
        try (InputStream nameInput = Files.newInputStream(name);
                InputStream emptyInput = Files.newInputStream(emptyLine);
                NativeImage nameImage = NativeImage.read(nameInput);
                NativeImage emptyImage = NativeImage.read(emptyInput)) {
            context.runOnClient(client -> check(nameImage, emptyImage, client));
        } catch (IOException failure) {
            throw new AssertionError("Expected readable screenshots at " + name, failure);
        }
        checkBadges(context);
    }

    /** Each badge is drawn as its own icon, in a place of eight by eight pixels before the name. */
    private static void checkBadges(final ClientGameTestContext context) {
        ClientGameTestCommands.clearChat(context);
        context.runOnClient(
                client -> {
                    final TextureAtlas atlas =
                            client.getAtlasManager().getAtlasOrThrow(AtlasIds.GUI);
                    for (final EnumTwitchBadge badge : EnumTwitchBadge.values()) {
                        if (atlas.getSprite(badge.sprite()) == atlas.missingSprite()) {
                            throw new AssertionError("Expected an icon at " + badge.sprite());
                        }
                    }
                    final Bot bot = new Bot();
                    try {
                        bot.receiveMessage(
                                List.of(
                                        new TwitchBadge(
                                                EnumTwitchBadge.BROADCASTER, "Broadcaster")),
                                "riverside_live",
                                "iron farm when");
                    } finally {
                        bot.close();
                    }
                });
        ClientGameTestCommands.awaitChat(context, "[Broadcaster] " + MESSAGE);
        context.waitTicks(2);
        final Path badge = context.takeScreenshot("simpletwitchchat-badge");
        try (InputStream input = Files.newInputStream(badge);
                NativeImage image = NativeImage.read(input)) {
            context.runOnClient(
                    client -> {
                        final int scale = client.getWindow().getGuiScale();
                        final int bottom = client.getWindow().getGuiScaledHeight() - CHAT_BOTTOM;
                        int red = 0;
                        for (int x = CHAT_TEXT_X; x < CHAT_TEXT_X + BADGE_SIZE; x++) {
                            for (int y = bottom - client.font.lineHeight; y < bottom; y++) {
                                final int pixel = image.getPixel(x * scale, y * scale);
                                if (ARGB.red(pixel)
                                        > 2 * Math.max(ARGB.green(pixel), ARGB.blue(pixel))) {
                                    red++;
                                }
                            }
                        }
                        if (red < BADGE_SIZE * BADGE_SIZE / 2) {
                            throw new AssertionError(
                                    "Expected the red badge of the streamer before the name, but"
                                            + " only "
                                            + red
                                            + " of its pixels are red");
                        }
                    });
        } catch (IOException failure) {
            throw new AssertionError("Expected a readable screenshot at " + badge, failure);
        }
    }

    private static void check(
            final NativeImage nameImage, final NativeImage emptyImage, final Minecraft client) {
        final int scale = client.getWindow().getGuiScale();
        final int bottom = client.getWindow().getGuiScaledHeight() - CHAT_BOTTOM;
        int name = 0;
        double box = 0.0;
        for (int x = CHAT_TEXT_X; x < CHAT_TEXT_X + client.font.width(NAME); x++) {
            for (int y = bottom - client.font.lineHeight; y < bottom; y++) {
                final int pixel = nameImage.getPixel(x * scale, y * scale);
                name = luminance(pixel) > luminance(name) ? pixel : name;
                box = Math.max(box, luminance(emptyImage.getPixel(x * scale, y * scale)));
            }
        }

        final double contrast = (luminance(name) + CONTRAST_OFFSET) / (box + CONTRAST_OFFSET);
        final boolean purple =
                ARGB.blue(name) > ARGB.red(name) && ARGB.red(name) > ARGB.green(name);
        if (contrast < MINIMUM_CONTRAST || !purple) {
            throw new AssertionError(
                    "Expected a purple Twitch name that is readable on the chat box, but it is "
                            + Integer.toHexString(name)
                            + " with a contrast of "
                            + contrast);
        }
    }

    // https://www.w3.org/TR/WCAG22/#dfn-relative-luminance
    private static double luminance(final int pixel) {
        return 0.2126 * ARGB.srgbToLinearChannel(ARGB.red(pixel))
                + 0.7152 * ARGB.srgbToLinearChannel(ARGB.green(pixel))
                + 0.0722 * ARGB.srgbToLinearChannel(ARGB.blue(pixel));
    }
}
