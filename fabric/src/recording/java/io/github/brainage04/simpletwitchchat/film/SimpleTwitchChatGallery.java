package io.github.brainage04.simpletwitchchat.film;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.brainage04.minecraftmodconventions.ClientGameTestCommands;
import io.github.brainage04.minecraftmodconventions.ClientGameTestMouse;
import io.github.brainage04.minecraftmodconventions.GalleryKit;
import io.github.brainage04.minecraftmodconventions.GalleryView;
import io.github.brainage04.minecraftmodconventions.NaturalGallery;
import io.github.brainage04.simpletwitchchat.twitch.InstalledChatbot;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Takes the three store pictures of SimpleTwitchChat, each in another place. {@link TwitchStandIn}
 * is the Twitch channel.
 */
@SuppressWarnings("UnstableApiUsage") // Fabric marks its client GameTest API experimental
public final class SimpleTwitchChatGallery implements FabricClientGameTest {
    // The places are picked for the clearing-frozen-peak-ring world in gallery-worlds.json.
    private static final GalleryView PLAINS = new GalleryView(104.5D, 93.0D, 0.5D, -16.0F, 12.0F);
    private static final GalleryView MEADOW =
            new GalleryView(-1903.5D, 94.0D, 1704.5D, 96.4F, 12.0F);
    private static final GalleryView HILLTOP =
            new GalleryView(-10.5D, 120.0D, -290.5D, 131.6F, 12.0F);

    private static final int HOVER_TICKS = 6;

    @Override
    public void runTest(final ClientGameTestContext context) {
        // film-setting: nothing may attack the viewer while the chat is open
        NaturalGallery.run(
                context,
                Difficulty.PEACEFUL,
                _ -> PLAINS,
                gallery -> {
                    try {
                        takePictures(gallery);
                    } finally {
                        InstalledChatbot.close();
                        TwitchStandIn.get().stop();
                    }
                });
    }

    private static void takePictures(final NaturalGallery gallery) {
        final ClientGameTestContext context = gallery.context();
        final SimpleTwitchChatShowcase chat = new SimpleTwitchChatShowcase(context);
        gallery.arrive(HILLTOP, kit(), _ -> {});
        // The prompt a player gets on joining. The chat was cleared after the join.
        context.runOnClient(client -> InstalledChatbot.onJoin());
        ClientGameTestCommands.awaitChat(context, "you must authorise");
        if (gallery.wants("03-log-in-from-the-chat")) {
            chat.openChat(options -> options.keyChat);
            ClientGameTestMouse.glideTo(context, chat.link());
            context.waitTicks(HOVER_TICKS);
            gallery.capture("03-log-in-from-the-chat");
            chat.press(InputConstants.KEY_ESCAPE);
            context.waitForScreen(null);
        }
        TwitchStandIn.get().approveLogin();
        ClientGameTestCommands.awaitChat(context, "has now been authorised");
        if (gallery.wants("01-read-your-viewers")) {
            gallery.arrive(PLAINS, kit(), _ -> {});
            chat.say("Found a spot for the cabin");
            chat.viewer("MossyPebble", "hello from Twitch!");
            chat.viewer("LanternFox", "love this view");
            chat.viewer("MossyPebble", "what are you building next?");
            gallery.capture("01-read-your-viewers");
        }
        if (gallery.wants("02-answer-from-the-game")) {
            gallery.arrive(MEADOW, kit(), _ -> {});
            chat.viewer("LanternFox", "love this view");
            chat.viewer("MossyPebble", "what are you building next?");
            chat.openChat(options -> options.keyCommand);
            chat.type("twc A lighthouse!");
            gallery.capture("02-answer-from-the-game");
            chat.press(InputConstants.KEY_ESCAPE);
            context.waitForScreen(null);
        }
    }

    private static GalleryKit kit() {
        return GalleryKit.wearing(
                        Items.IRON_HELMET,
                        Items.DIAMOND_CHESTPLATE,
                        Items.IRON_LEGGINGS,
                        Items.DIAMOND_BOOTS)
                .hotbar(
                        new ItemStack(Items.DIAMOND_SWORD),
                        new ItemStack(Items.IRON_AXE),
                        new ItemStack(Items.IRON_SHOVEL),
                        new ItemStack(Items.DIAMOND_PICKAXE),
                        new ItemStack(Items.BREAD, 23),
                        new ItemStack(Items.GOLDEN_APPLE, 3),
                        new ItemStack(Items.LAVA_BUCKET),
                        new ItemStack(Items.COBBLESTONE, 52),
                        new ItemStack(Items.WATER_BUCKET))
                .vitals(18.0F, 17, 14, 0.4F, 0.0F);
    }
}
