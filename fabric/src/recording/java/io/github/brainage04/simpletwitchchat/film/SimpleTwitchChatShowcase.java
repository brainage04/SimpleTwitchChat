package io.github.brainage04.simpletwitchchat.film;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.brainage04.minecraftmodconventions.ClientGameTestCommands;
import io.github.brainage04.minecraftmodconventions.ClientGameTestMouse;
import io.github.brainage04.minecraftmodconventions.ClientGameTestPlayerActions;
import io.github.brainage04.minecraftmodconventions.ClientGameTestRecorder;
import io.github.brainage04.minecraftmodconventions.ClientGameTestServers;
import io.github.brainage04.minecraftmodconventions.ClientGameTestStages;
import io.github.brainage04.minecraftmodconventions.ClientGameTestTyping;
import io.github.brainage04.minecraftmodconventions.ClientGameTestWaits;
import io.github.brainage04.simpletwitchchat.command.TwitchChatCommands;
import io.github.brainage04.simpletwitchchat.twitch.InstalledChatbot;
import java.util.List;
import java.util.Properties;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec2;

/**
 * The film of SimpleTwitchChat: a streamer writes in Minecraft's chat, then logs in to Twitch and
 * talks with viewers from the same chat. {@link TwitchStandIn} is their Twitch channel.
 */
@SuppressWarnings("UnstableApiUsage") // Fabric's GameTest API is marked unstable
public final class SimpleTwitchChatShowcase {
    private static final int VIEW_CHUNKS = 12;

    private static final int SETTLED_TICKS = 40;
    private static final int LOAD_TIMEOUT_TICKS = 2400;
    private static final int TIMEOUT_TICKS = 200;
    private static final int BADGE_READ_TICKS = 20;

    /**
     * The chat's first line starts 4 pixels from the left and 40 above the lower edge, and each
     * line is 9 high (26.3 ChatComponent.java:148-165). A badge is as wide as a line is high.
     */
    private static final int CHAT_LEFT = 4;

    private static final int CHAT_BOTTOM = 40;
    private static final int CHAT_LINE = 9;

    private final ClientGameTestContext context;

    SimpleTwitchChatShowcase(final ClientGameTestContext context) {
        this.context = context;
    }

    public static void film(final ClientGameTestContext context) {
        final Properties properties = ClientGameTestServers.flatServerProperties();
        properties.setProperty("view-distance", Integer.toString(VIEW_CHUNKS));
        ClientGameTestServers.withDedicatedServer(
                context,
                properties,
                "SimpleTwitchChat showcase",
                server -> {
                    ClientGameTestStages.allowSettingForTake(
                            context, "autoSuggestions", "Complete the mod's commands while typing");
                    context.runOnClient(client -> client.options.autoSuggestions().set(true));
                    server.runOnServer(SimpleTwitchChatShowcase::buildCabin);
                },
                server -> {
                    try {
                        new SimpleTwitchChatShowcase(context).film();
                    } finally {
                        InstalledChatbot.close();
                        TwitchStandIn.get().stop();
                    }
                });
    }

    private void film() {
        // The server sends chunks only as far as the client last asked for.
        ClientGameTestStages.allowSettingForTake(
                this.context, "renderDistance", "Load the whole scene before the film starts");
        this.context.runOnClient(
                client -> {
                    client.options.renderDistance().set(VIEW_CHUNKS);
                    client.options.broadcastOptions();
                });
        ClientGameTestWaits.waitForWholeView(this.context, SETTLED_TICKS, LOAD_TIMEOUT_TICKS);

        this.stage(
                "chat.vanilla",
                "Talk to your Twitch viewers",
                "Vanilla behavior (messages stay on the Minecraft server)",
                () -> {
                    this.say("hi chat");
                    ClientGameTestCommands.awaitChat(this.context, "> hi chat");
                });

        this.stage(
                "twitch.login",
                "Log in to Twitch",
                "Copy the link from your chat and approve it in your browser",
                () -> {
                    // The prompt a player gets on joining. This stage starts with an empty chat.
                    this.context.runOnClient(client -> InstalledChatbot.onJoin());
                    ClientGameTestCommands.awaitChat(this.context, "you must authorize");
                    this.rest(10);
                    this.openChat(options -> options.keyChat);
                    this.click(this.link());
                    this.context.waitForScreen(ConfirmLinkScreen.class);
                    this.rest(16);
                    this.click(this.copyButton());
                    this.context.waitForScreen(ChatScreen.class);
                    this.press(InputConstants.KEY_ESCAPE);
                    this.context.waitForScreen(null);
                    TwitchStandIn.get().approveLogin();
                    // The mod asks Twitch once a second whether the player has approved.
                    ClientGameTestStages.hold(
                            () ->
                                    ClientGameTestCommands.awaitChat(
                                            this.context, "has now been authorized"));
                });
        this.context.waitTicks(SETTLED_TICKS);

        this.stage(
                "twitch.read",
                "Read Twitch chat while you play",
                "Messages appear in the game's chat, with the badges of moderators and subscribers",
                () -> {
                    this.viewer("MossyPebble", "hello from twitch");
                    this.rest(16);
                    this.viewer("HarborOwl", "nice cabin");
                    this.rest(16);
                    this.viewer("LanternFox", "what are you building next?");
                });
        this.nextStage(
                "twitch.send",
                "Answer from the game",
                "/twc or /twitchchat sends one message to Twitch",
                () -> {
                    this.command("/twc an iron farm");
                    this.onTwitch("an iron farm");
                    this.rest(12);
                    this.viewer("LanternFox", "good idea");
                });
        this.nextStage(
                "twitch.badges",
                "See who is writing",
                "Point at a badge to read what it stands for, and how long somebody has subscribed",
                () -> {
                    this.viewer("PixelFern", "iron farm when");
                    this.rest(6);
                    this.openChat(options -> options.keyChat);
                    for (final String writer :
                            List.of(
                                    "pixelfern",
                                    "lanternfox",
                                    TwitchStandIn.CHANNEL,
                                    "mossypebble")) {
                        ClientGameTestMouse.glideTo(this.context, this.badge(writer));
                        this.rest(BADGE_READ_TICKS);
                    }
                    this.press(InputConstants.KEY_ESCAPE);
                    this.context.waitForScreen(null);
                });
        this.nextStage(
                "twitch.refused",
                "See why Twitch refused a message",
                "Such as the same message sent again right away",
                () -> {
                    TwitchStandIn.get()
                            .refuseNext(
                                    "Your message was not sent because it is identical to the"
                                            + " previous one you sent, less than 30 seconds ago.");
                    this.command("/twc an iron farm");
                    ClientGameTestCommands.awaitChat(this.context, "Twitch: Your message was not");
                });
        this.stage(
                "twitch.default",
                "Send everything to Twitch",
                "/twitchchat without a message switches your chat to Twitch",
                () -> {
                    this.command("/twitchchat");
                    this.expectTwitchDefault(true);
                    this.rest(12);
                    this.say("no commands needed now");
                    this.onTwitch("no commands needed now");
                });
        this.stage(
                "minecraft.default",
                "And back to Minecraft",
                "Run it again to talk on the Minecraft server",
                () -> {
                    this.command("/twitchchat");
                    this.expectTwitchDefault(false);
                    this.rest(12);
                    this.say("back on the server");
                    ClientGameTestCommands.awaitChat(this.context, "> back on the server");
                });
        TwitchStandIn.get().awaitApproval();
        this.stage(
                "twitch.again",
                "Wrong code or another account?",
                "/regenerateauthurl logs out and gives you a new link",
                () -> {
                    this.command("/regenerateauthurl");
                    ClientGameTestCommands.awaitChat(this.context, "you must authorize");
                });
    }

    private void stage(
            final String id, final String title, final String subtitle, final Runnable action) {
        ClientGameTestCommands.clearChat(this.context);
        this.nextStage(id, title, subtitle, action);
    }

    /** A scene that answers what the chat already shows. */
    private void nextStage(
            final String id, final String title, final String subtitle, final Runnable action) {
        ClientGameTestStages.markStage(id);
        ClientGameTestRecorder.showStep(this.context, id, title, subtitle);
        action.run();
        ClientGameTestStages.endStage(this.context, id);
    }

    private void rest(final int ticks) {
        ClientGameTestStages.hold(this.context, ticks);
    }

    void press(final int key) {
        this.context.getInput().holdKeyFor(key, ClientGameTestPlayerActions.VISIBLE_PRESS_TICKS);
        this.context.waitTicks(ClientGameTestPlayerActions.RELEASED_GAP_TICKS);
    }

    void openChat(final Function<Options, KeyMapping> key) {
        this.context.getInput().pressKey(key);
        this.context.waitForScreen(ChatScreen.class);
        this.rest(4);
    }

    void say(final String message) {
        this.rest(6);
        this.openChat(options -> options.keyChat);
        this.typeAndSend(message);
    }

    /** Opens the chat with the command key, which puts the slash there, and types the rest. */
    private void command(final String command) {
        this.rest(6);
        this.openChat(options -> options.keyCommand);
        this.typeAndSend(command.substring(1));
    }

    private void typeAndSend(final String text) {
        // One letter changes too few pixels for the check on frozen pictures.
        ClientGameTestStages.hold(() -> this.type(text));
        this.press(InputConstants.KEY_RETURN);
        this.context.waitForScreen(null);
    }

    void type(final String text) {
        ClientGameTestTyping.type(this.context, text);
    }

    void viewer(final String name, final String message) {
        TwitchStandIn.get().say(name, message);
        ClientGameTestCommands.awaitChat(this.context, message);
    }

    private void onTwitch(final String message) {
        ClientGameTestCommands.awaitChat(
                this.context, "[" + TwitchStandIn.CHANNEL + "] " + message);
        this.context.waitFor(client -> TwitchStandIn.get().received(message), TIMEOUT_TICKS);
        if (ClientGameTestCommands.chatLines(this.context).stream()
                .anyMatch(line -> line.contains("> " + message))) {
            throw new AssertionError("The message also reached the Minecraft server: " + message);
        }
    }

    private void expectTwitchDefault(final boolean expected) {
        this.context.waitFor(
                client -> TwitchChatCommands.twitchIsDefault() == expected, TIMEOUT_TICKS);
    }

    private void click(final Vec2 target) {
        ClientGameTestMouse.glideTo(this.context, target);
        this.rest(10);
        ClientGameTestPlayerActions.clickMouse(this.context, InputConstants.MOUSE_BUTTON_LEFT);
    }

    /** The badge in front of the newest message of a Twitch login, which is in lower case. */
    private Vec2 badge(final String writer) {
        final List<String> newestFirst = ClientGameTestCommands.chatLines(this.context);
        for (int line = 0; line < newestFirst.size(); line++) {
            if (newestFirst.get(line).contains("[" + writer + "]")) {
                final int fromBottom = CHAT_BOTTOM + line * CHAT_LINE + CHAT_LINE / 2;
                return this.context.computeOnClient(
                        client ->
                                new Vec2(
                                        CHAT_LEFT + CHAT_LINE / 2.0F,
                                        client.getWindow().getGuiScaledHeight() - fromBottom));
            }
        }
        throw new AssertionError("The chat has no message by " + writer);
    }

    Vec2 link() {
        return this.context.computeOnClient(SimpleTwitchChatShowcase::linkInChat);
    }

    private static Vec2 linkInChat(final Minecraft client) {
        final int width = client.getWindow().getGuiScaledWidth();
        final int height = client.getWindow().getGuiScaledHeight();
        for (int y = height / 2; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (isLink(client, x, y, height)) {
                    int right = x;
                    int bottom = y;
                    while (isLink(client, right + 1, y, height)) {
                        right++;
                    }
                    while (isLink(client, x, bottom + 1, height)) {
                        bottom++;
                    }
                    return new Vec2((x + right) / 2.0F, (y + bottom) / 2.0F);
                }
            }
        }
        throw new AssertionError("The chat shows no link");
    }

    private static boolean isLink(
            final Minecraft client, final int x, final int y, final int height) {
        final ActiveTextCollector.ClickableStyleFinder finder =
                new ActiveTextCollector.ClickableStyleFinder(client.font, x, y);
        client.gui
                .hud
                .getChat()
                .captureClickableText(
                        finder,
                        height,
                        client.gui.hud.getGuiTicks(),
                        ChatComponent.DisplayMode.FOREGROUND);
        final Style style = finder.result();
        return style != null && style.getClickEvent() instanceof ClickEvent.OpenUrl;
    }

    /** Opening the link would start a browser on the computer that records the film. */
    private Vec2 copyButton() {
        return this.context.computeOnClient(
                client ->
                        client.gui.screen().children().stream()
                                .filter(AbstractWidget.class::isInstance)
                                .map(AbstractWidget.class::cast)
                                .filter(
                                        widget ->
                                                widget.getMessage()
                                                        .equals(
                                                                CommonComponents
                                                                        .GUI_COPY_TO_CLIPBOARD))
                                .map(
                                        widget ->
                                                new Vec2(
                                                        widget.getX() + widget.getWidth() / 2.0F,
                                                        widget.getY() + widget.getHeight() / 2.0F))
                                .findFirst()
                                .orElseThrow());
    }

    private static void buildCabin(final MinecraftServer server) {
        // A fill command fails where a chunk is not loaded yet.
        for (int x = -1; x <= 0; x++) {
            for (int z = -1; z <= 1; z++) {
                server.overworld().getChunk(x, z);
            }
        }
        server.setRespawnData(
                LevelData.RespawnData.of(Level.OVERWORLD, new BlockPos(0, -60, 0), 0.0F, 0.0F));
        for (final String command :
                List.of(
                        "gamerule respawn_radius 0",
                        // film-setting: the light stays the same through the film
                        "gamerule advance_time false",
                        // film-setting: no rain over the captions
                        "gamerule advance_weather false",
                        "gamerule spawn_mobs false",
                        // film-setting: set once, before the player joins
                        "time set noon",
                        "fill -1 -61 -3 1 -61 12 minecraft:dirt_path",
                        "fill -5 -60 13 5 -56 20 minecraft:spruce_planks hollow",
                        "fill -5 -60 13 -5 -56 13 minecraft:spruce_log",
                        "fill 5 -60 13 5 -56 13 minecraft:spruce_log",
                        "fill 0 -60 13 0 -59 13 minecraft:air",
                        "fill -3 -59 13 -2 -58 13 minecraft:glass_pane[east=true,west=true]",
                        "fill 2 -59 13 3 -58 13 minecraft:glass_pane[east=true,west=true]",
                        "fill -6 -55 12 6 -55 21 minecraft:dark_oak_planks",
                        "fill -5 -54 14 5 -54 19 minecraft:dark_oak_planks",
                        "fill -4 -53 16 4 -53 17 minecraft:dark_oak_planks",
                        "setblock -1 -58 12 minecraft:wall_torch[facing=north]",
                        "setblock 1 -58 12 minecraft:wall_torch[facing=north]",
                        "place feature minecraft:oak -10 -60 15",
                        "place feature minecraft:oak 11 -60 17",
                        "fill -4 -60 10 -2 -60 11 minecraft:poppy",
                        "fill 2 -60 10 4 -60 11 minecraft:cornflower")) {
            server.getCommands()
                    .performPrefixedCommand(
                            server.createCommandSourceStack()
                                    .withPermission(PermissionSet.ALL_PERMISSIONS)
                                    .withSuppressedOutput(),
                            command);
        }
    }
}
