package io.github.brainage04.simpletwitchchat.twitch;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.brainage04.minecraftmodconventions.ClientGameTestCommands;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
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
            final double contrast =
                    context.computeOnClient(
                            client -> {
                                final int nameEnd = CHAT_TEXT_X + client.font.width(NAME);
                                final int messageEnd = CHAT_TEXT_X + client.font.width(MESSAGE);
                                final int bottom =
                                        client.getWindow().getGuiScaledHeight() - CHAT_BOTTOM;
                                final int top = bottom - client.font.lineHeight;
                                final int scale = client.getWindow().getGuiScale();
                                final double name =
                                        luminance(
                                                image,
                                                CHAT_TEXT_X,
                                                nameEnd,
                                                top,
                                                bottom,
                                                scale,
                                                true);
                                final double box =
                                        luminance(
                                                image,
                                                messageEnd + CHAT_TEXT_X,
                                                2 * messageEnd,
                                                top,
                                                bottom,
                                                scale,
                                                false);
                                return (name + CONTRAST_OFFSET) / (box + CONTRAST_OFFSET);
                            });
            if (contrast < MINIMUM_CONTRAST) {
                throw new AssertionError(
                        "Expected the Twitch name to be readable on the chat box, but its contrast is "
                                + contrast);
            }
        } catch (IOException failure) {
            throw new AssertionError("Expected a readable screenshot at " + picture, failure);
        }
    }

    /** The brightest pixel's luminance, which is the text's, or the average of all pixels. */
    private static double luminance(
            final NativeImage image,
            final int left,
            final int right,
            final int top,
            final int bottom,
            final int scale,
            final boolean brightest) {
        double highest = 0.0;
        double sum = 0.0;
        for (int x = left * scale; x < right * scale; x++) {
            for (int y = top * scale; y < bottom * scale; y++) {
                final int pixel = image.getPixel(x, y);
                final double luminance =
                        0.2126 * ARGB.srgbToLinearChannel(ARGB.red(pixel))
                                + 0.7152 * ARGB.srgbToLinearChannel(ARGB.green(pixel))
                                + 0.0722 * ARGB.srgbToLinearChannel(ARGB.blue(pixel));
                highest = Math.max(highest, luminance);
                sum += luminance;
            }
        }
        return brightest ? highest : sum / ((right - left) * scale * (bottom - top) * scale);
    }
}
