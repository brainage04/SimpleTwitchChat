package io.github.brainage04.simpletwitchchat.film;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.brainage04.minecraftmodconventions.GameTestRecorderEnvironment;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Twitch's login and chat on this computer, with a made-up channel. The mod's own Twitch library
 * talks to it.
 */
public final class TwitchStandIn {
    static final String CHANNEL = "riverside_live";

    /** The viewers who are more than a passer-by. */
    private static final Map<String, String> BADGES =
            Map.of(
                    "MossyPebble", "moderator/1",
                    "LanternFox", "subscriber/12",
                    "PixelFern", "vip/1");

    /** Twitch names the months of a subscriber here. */
    private static final Map<String, String> BADGE_INFO = Map.of("LanternFox", "subscriber/16");

    /** Starts the servers on first use, so that {@link #isUsed} alone starts none. */
    private static final class Holder {
        private static final TwitchStandIn INSTANCE = new TwitchStandIn();
    }

    private static final int OK = 200;
    private static final int BAD_REQUEST = 400;

    // RFC 6455, sections 1.3 and 5.2.
    private static final String ACCEPT_SUFFIX = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int FINAL_FRAME = 0x80;
    private static final int OPCODE = 0x0F;
    private static final int LENGTH = 0x7F;
    private static final int LENGTH_IN_2_BYTES = 126;
    private static final int LENGTH_IN_8_BYTES = 127;
    private static final int MASK_BYTES = 4;
    private static final int TEXT = 1;
    private static final int CLOSE = 8;
    private static final int PING = 9;
    private static final int PONG = 10;

    private final HttpServer login;
    private final ServerSocket chat;
    private final List<String> received = new CopyOnWriteArrayList<>();
    private volatile boolean approved;
    private volatile String refusal;
    private volatile OutputStream viewer;

    private TwitchStandIn() {
        try {
            final InetAddress here = InetAddress.getByName("127.0.0.1");
            this.login = HttpServer.create(new InetSocketAddress(here, 0), 0);
            this.chat = new ServerSocket(0, 1, here);
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
        this.login.createContext(
                "/device",
                exchange ->
                        answer(
                                exchange,
                                OK,
                                """
                                {"device_code": "film", "user_code": "RIVERSDE", "expires_in": 1800,
                                 "interval": 1,
                                 "verification_uri": "https://www.twitch.tv/activate"}
                                """));
        this.login.createContext(
                "/token",
                exchange -> {
                    if (this.approved) {
                        answer(
                                exchange,
                                OK,
                                """
                                {"access_token": "film", "refresh_token": "film", "expires_in": 14400,
                                 "scope": ["chat:read", "chat:edit"], "token_type": "bearer"}
                                """);
                    } else {
                        answer(
                                exchange,
                                BAD_REQUEST,
                                "{\"status\": 400, \"message\": \"authorization_pending\"}");
                    }
                });
        this.login.createContext(
                "/validate",
                exchange ->
                        answer(
                                exchange,
                                OK,
                                """
                                {"client_id": "film", "login": "%s", "user_id": "1001",
                                 "scopes": ["chat:read", "chat:edit"], "expires_in": 14400}
                                """
                                        .formatted(CHANNEL)));
        this.login.start();
        Thread.ofPlatform().name("film-twitch-chat").daemon(true).start(this::serveChat);
    }

    /** In a film and in the gallery, but not in the mod's own GameTests. */
    public static boolean isUsed() {
        return GameTestRecorderEnvironment.isFilm()
                || System.getProperty("gallery.outputDir") != null;
    }

    public static TwitchStandIn get() {
        return Holder.INSTANCE;
    }

    public String loginUrl() {
        return "http://127.0.0.1:" + this.login.getAddress().getPort();
    }

    public String chatUrl() {
        return "ws://127.0.0.1:" + this.chat.getLocalPort();
    }

    /** The login server's thread would keep the game from closing. */
    void stop() {
        this.login.stop(0);
    }

    void approveLogin() {
        this.approved = true;
    }

    void awaitApproval() {
        this.approved = false;
    }

    void refuseNext(final String reason) {
        this.refusal = reason;
    }

    boolean received(final String message) {
        return this.received.contains(message);
    }

    void say(final String name, final String message) {
        final String login = name.toLowerCase(Locale.ROOT);
        this.send(
                "@badge-info=%s;badges=%s;display-name=%s;room-id=1001;user-id=%d :%s!%s@%s.tmi.twitch.tv PRIVMSG #%s :%s"
                        .formatted(
                                BADGE_INFO.getOrDefault(name, ""),
                                BADGES.getOrDefault(name, ""),
                                name,
                                Integer.toUnsignedLong(name.hashCode()),
                                login,
                                login,
                                login,
                                CHANNEL,
                                message));
    }

    private static void answer(final HttpExchange exchange, final int status, final String json)
            throws IOException {
        final byte[] body = json.getBytes(StandardCharsets.UTF_8);
        try (exchange) {
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private void serveChat() {
        while (true) {
            try (Socket socket = this.chat.accept()) {
                this.serve(new DataInputStream(socket.getInputStream()), socket.getOutputStream());
            } catch (final IOException closed) {
                this.viewer = null;
            }
        }
    }

    private void serve(final DataInputStream in, final OutputStream out) throws IOException {
        String key = "";
        for (String header = line(in); !header.isEmpty(); header = line(in)) {
            if (header.regionMatches(true, 0, "Sec-WebSocket-Key:", 0, 18)) {
                key = header.substring(18).strip();
            }
        }
        out.write(
                "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: %s\r\n\r\n"
                        .formatted(accept(key))
                        .getBytes(StandardCharsets.US_ASCII));
        this.viewer = out;
        while (true) {
            final int opcode = in.readUnsignedByte() & OPCODE;
            final int shortLength = in.readUnsignedByte() & LENGTH;
            final int length =
                    switch (shortLength) {
                        case LENGTH_IN_2_BYTES -> in.readUnsignedShort();
                        case LENGTH_IN_8_BYTES -> Math.toIntExact(in.readLong());
                        default -> shortLength;
                    };
            final byte[] mask = in.readNBytes(MASK_BYTES);
            final byte[] payload = in.readNBytes(length);
            for (int index = 0; index < payload.length; index++) {
                payload[index] ^= mask[index % MASK_BYTES];
            }
            switch (opcode) {
                case TEXT ->
                        new String(payload, StandardCharsets.UTF_8).lines().forEach(this::hear);
                case PING -> this.frame(PONG, payload);
                case CLOSE -> {
                    this.frame(CLOSE, payload);
                    return;
                }
                default -> {}
            }
        }
    }

    private void hear(final String line) {
        // A message can start with tags: @client-nonce=... PRIVMSG #channel :text
        final boolean tagged = line.startsWith("@");
        final String tags = tagged ? line.substring(1, line.indexOf(' ')) : "";
        final String[] words =
                (tagged ? line.substring(line.indexOf(' ') + 1) : line).split(" ", 3);
        switch (words[0].toUpperCase(Locale.ROOT)) {
            case "PING" -> this.send(":tmi.twitch.tv PONG tmi.twitch.tv");
            case "NICK" -> this.send(":tmi.twitch.tv 001 %s :Welcome, GLHF!".formatted(words[1]));
            case "JOIN" -> this.send(":tmi.twitch.tv USERSTATE #" + CHANNEL);
            case "PRIVMSG" -> {
                final String reason = this.refusal;
                this.refusal = null;
                if (reason == null) {
                    this.received.add(words[2].substring(1));
                    this.send(
                            "@badges=broadcaster/1;%s;id=%s :tmi.twitch.tv USERSTATE #%s"
                                    .formatted(tags, UUID.randomUUID(), CHANNEL));
                } else {
                    this.send(
                            "@msg-id=msg_duplicate :tmi.twitch.tv NOTICE #%s :%s"
                                    .formatted(CHANNEL, reason));
                }
            }
            default -> {}
        }
    }

    private void send(final String line) {
        try {
            this.frame(TEXT, (line + "\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private synchronized void frame(final int opcode, final byte[] payload) throws IOException {
        final ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(FINAL_FRAME | opcode);
        if (payload.length < LENGTH_IN_2_BYTES) {
            frame.write(payload.length);
        } else {
            frame.write(LENGTH_IN_2_BYTES);
            frame.write(payload.length >>> Byte.SIZE);
            frame.write(payload.length);
        }
        frame.write(payload);
        this.viewer.write(frame.toByteArray());
        this.viewer.flush();
    }

    private static String line(final DataInputStream in) throws IOException {
        final StringBuilder line = new StringBuilder();
        for (int letter = in.readUnsignedByte(); letter != '\n'; letter = in.readUnsignedByte()) {
            line.append((char) letter);
        }
        return line.toString().strip();
    }

    private static String accept(final String key) {
        try {
            return Base64.getEncoder()
                    .encodeToString(
                            MessageDigest.getInstance("SHA-1")
                                    .digest(
                                            (key + ACCEPT_SUFFIX)
                                                    .getBytes(StandardCharsets.US_ASCII)));
        } catch (final NoSuchAlgorithmException failure) {
            throw new AssertionError(failure);
        }
    }
}
