package io.github.brainage04.simpletwitchchat.twitch;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.brainage04.minecraftmodconventions.ClientGameTestCommands;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ARGB;

/** The Twitch name in chat was once dark purple, with a contrast of 2.16 to the chat box. */
@SuppressWarnings("UnstableApiUsage") // Fabric's client GameTest API is experimental
public final class TwitchNameSteps {
    private static final String NAME = "[riverside_live]";
    private static final String MESSAGE = NAME + " A lighthouse!";

    // WCAG 2.2, success criterion 1.4.3: https://www.w3.org/TR/WCAG22/#contrast-minimum
    private static final double MINIMUM_CONTRAST = 4.5;
    private static final double CONTRAST_OFFSET = 0.05;

    // Where the newest chat line is drawn: ChatComponent.java:46 and :47.
    private static final int CHAT_TEXT_X = 4;
    private static final int CHAT_BOTTOM = 40;

    private TwitchNameSteps() {}

    public static void run(final ClientGameTestContext context) {
        context.getInput().lookAt(0.0F, 60.0F);
        ClientGameTestCommands.clearChat(context);
        context.runOnClient(
                client -> {
                    final Bot bot = new Bot();
                    try {
                        bot.receiveMessage("riverside_live", "A lighthouse!");
                    } finally {
                        bot.close();
                    }
                });
        ClientGameTestCommands.awaitChat(context, MESSAGE);
        context.waitTicks(2);
        final Path picture = context.takeScreenshot("simpletwitchchat-name");
        try (InputStream input = Files.newInputStream(picture);
                NativeImage image = NativeImage.read(input)) {
            context.runOnClient(client -> check(image, client));
        } catch (IOException failure) {
            throw new AssertionError("Expected a readable screenshot at " + picture, failure);
        }
    }

    private static void check(final NativeImage image, final Minecraft client) {
        final int scale = client.getWindow().getGuiScale();
        final int bottom = client.getWindow().getGuiScaledHeight() - CHAT_BOTTOM;
        final int top = bottom - client.font.lineHeight;
        final int messageEnd = CHAT_TEXT_X + client.font.width(MESSAGE);

        int name = 0;
        for (int x = CHAT_TEXT_X; x < CHAT_TEXT_X + client.font.width(NAME); x++) {
            for (int y = top; y < bottom; y++) {
                final int pixel = image.getPixel(x * scale, y * scale);
                name = luminance(pixel) > luminance(name) ? pixel : name;
            }
        }
        double box = 0.0;
        for (int x = messageEnd + CHAT_TEXT_X; x < 2 * messageEnd; x++) {
            for (int y = top; y < bottom; y++) {
                box += luminance(image.getPixel(x * scale, y * scale));
            }
        }
        box /= (messageEnd - CHAT_TEXT_X) * (bottom - top);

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
