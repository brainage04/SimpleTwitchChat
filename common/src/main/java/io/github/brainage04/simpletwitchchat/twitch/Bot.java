package io.github.brainage04.simpletwitchchat.twitch;

import com.github.philippheuer.credentialmanager.CredentialManager;
import com.github.philippheuer.credentialmanager.CredentialManagerBuilder;
import com.github.philippheuer.credentialmanager.authcontroller.DeviceFlowController;
import com.github.philippheuer.credentialmanager.domain.OAuth2Credential;
import com.github.twitch4j.auth.domain.TwitchScopes;
import com.github.twitch4j.auth.providers.TwitchIdentityProvider;
import com.github.twitch4j.chat.TwitchChat;
import com.github.twitch4j.chat.TwitchChatBuilder;
import com.github.twitch4j.chat.events.ChatConnectionStateEvent;
import com.github.twitch4j.chat.events.channel.ChannelMessageEvent;
import com.github.twitch4j.chat.events.channel.ChannelNoticeEvent;
import com.github.twitch4j.chat.events.channel.UserStateEvent;
import com.github.twitch4j.client.websocket.domain.WebsocketConnectionState;
import com.github.twitch4j.common.util.ExponentialBackoffStrategy;
import com.github.twitch4j.util.IBackoffStrategy;
import io.github.brainage04.simpletwitchchat.SimpleTwitchChat;
import io.github.brainage04.simpletwitchchat.util.FeedbackUtils;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

public class Bot {
    private static final String CLIENT_ID = "0bw1jo9kaot6nn6utin49if1n6pjj4";
    private static final String NOT_AUTHORISED =
            "You have not authorised the SimpleTwitchChat bot! Please do so before trying to send messages to Twitch chat.";
    static final String NOT_CONNECTED =
            "Twitch chat is not connected yet. Please try again shortly.";
    static final String NOT_SENT = "Could not send your Twitch message. Please try again shortly.";
    static final String CLOSE_FAILED = "Could not close Twitch chat cleanly.";
    static final int CONNECTION_RETRIES = 8;

    /** A light tint of Twitch's purple. The brand purple is too dark on the chat box. */
    private static final int TWITCH_NAME_COLOUR = 0xBF94FF;

    // Twitch requires apps to validate a user token at start and hourly after that:
    // https://dev.twitch.tv/docs/authentication/validate-tokens/
    static final Duration LOGIN_CHECK_PERIOD = Duration.ofHours(1);

    static final String NOT_CONFIRMED =
            "Twitch did not confirm your message. Your Twitch chat shows whether it arrived.";

    private static final String REFUSED_MESSAGE = "msg_";

    // Over the rate limit Twitch answers nothing. Its limit counts messages in 30 seconds:
    // https://dev.twitch.tv/docs/chat/#rate-limits
    static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(30);

    private final TwitchLogin identityProvider;
    private final ScheduledThreadPoolExecutor executor;
    private final DeviceFlowController controller;
    private final CredentialManager credentialManager;
    private final BiFunction<OAuth2Credential, IBackoffStrategy, TwitchChat> clientFactory;
    private final Function<OAuth2Credential, Optional<Boolean>> loginCheck;
    private final Function<OAuth2Credential, Renewal> renewal;
    private final BiConsumer<String, String> messages;
    private final Consumer<String> errors;
    private final AtomicBoolean renewing = new AtomicBoolean();

    /** A refusal does not name its message, so only one message is under way at a time. */
    private final Deque<String> waiting = new ArrayDeque<>();

    private Outgoing underWay;
    private int overdueAnswers;
    private final Set<String> acceptedIds = new HashSet<>();
    private TwitchChat client;
    private String username;
    private OAuth2Credential credential;
    private Runnable connectionLost;
    private Runnable loginExpired;
    private boolean loginConfirmed;
    private boolean renewedDuringConnect;
    private boolean building;
    private volatile boolean closed;

    public Bot() {
        this(newExecutor(), null, null, null, null, Bot::appendTwitchMessage, Bot::appendError);
    }

    Bot(
            final ScheduledThreadPoolExecutor executor,
            final DeviceFlowController controller,
            final BiFunction<OAuth2Credential, IBackoffStrategy, TwitchChat> clientFactory,
            final Function<OAuth2Credential, Optional<Boolean>> loginCheck,
            final Function<OAuth2Credential, Renewal> renewal,
            final BiConsumer<String, String> messages,
            final Consumer<String> errors) {
        this.executor = executor;
        this.messages = messages;
        this.errors = errors;
        this.identityProvider =
                new TwitchLogin(CLIENT_ID, TwitchIdentityProvider.OFFICIAL_BASE_URL);
        this.controller = controller != null ? controller : new DeviceFlowController(executor, 0);
        this.credentialManager =
                CredentialManagerBuilder.builder()
                        .withAuthenticationController(this.controller)
                        .build();
        this.credentialManager.registerIdentityProvider(this.identityProvider);
        this.clientFactory = clientFactory != null ? clientFactory : this::createClient;
        this.loginCheck =
                loginCheck != null ? loginCheck : this.identityProvider::isCredentialValid;
        this.renewal = renewal != null ? renewal : this.identityProvider::renew;
    }

    // Daemon threads: a connection attempt that is still retrying must not keep the game process
    // alive after quitting, where the post-main watchdog would end it with a crash report
    // (Main.java:290).
    static ScheduledThreadPoolExecutor newExecutor() {
        final ScheduledThreadPoolExecutor executor =
                new ScheduledThreadPoolExecutor(
                        2, Thread.ofPlatform().name("t4j-bot-", 0).daemon(true).factory());
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    void executeAuthorization(final Runnable task) {
        this.executor.execute(task);
    }

    public URI authorize(
            final Consumer<OAuth2Credential> authorized, final Consumer<String> failed) {
        final var request =
                this.controller.startOAuth2DeviceAuthorizationGrantType(
                        this.identityProvider,
                        List.of(TwitchScopes.CHAT_READ, TwitchScopes.CHAT_EDIT),
                        response -> {
                            // CredentialManager uses null to report a cancelled device flow.
                            if (response == null) {
                                return;
                            }
                            if (response.getCredential() == null) {
                                failed.accept(
                                        "Twitch authorisation failed. Use /regenerateauthurl to try again.");
                            } else {
                                authorized.accept(response.getCredential());
                            }
                        });
        return URI.create(request.getCompleteUri());
    }

    private TwitchChat createClient(
            final OAuth2Credential credential, final IBackoffStrategy backoff) {
        return TwitchChatBuilder.builder()
                .withClientId(CLIENT_ID)
                .withScheduledThreadPoolExecutor(this.executor)
                .withCredentialManager(this.credentialManager)
                .withChatAccount(credential)
                .withConnectionBackoffStrategy(backoff)
                .build();
    }

    /**
     * Connects to Twitch chat on the calling thread, which the connection attempts can block for
     * minutes, so callers must not be the client thread. The bot's monitor is not held meanwhile.
     */
    public void start(
            final OAuth2Credential credential,
            final Runnable connectionLost,
            final Runnable loginExpired) {
        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.building = true;
            this.connectionLost = connectionLost;
            this.loginExpired = loginExpired;
        }
        final TwitchChat built;
        final ConnectionBackoff backoff = new ConnectionBackoff(this::connectionGaveUp);
        try {
            built = this.clientFactory.apply(credential, backoff);
        } catch (RuntimeException exception) {
            this.finishBuild();
            throw exception;
        }
        // TwitchChat connects in its constructor (TwitchChat.java:237) and retries on this thread
        // until it connects or gives up (WebsocketConnection.connect sleeps and calls reconnect
        // inside its lock), so every later attempt reconnects a session that was established.
        backoff.firstConnectionDone();
        if (!this.publish(built)) {
            try {
                built.close();
            } finally {
                this.executor.shutdownNow();
            }
            return;
        }
        final String account = credential.getUserName();
        if (account == null || account.isBlank()) {
            throw new IllegalArgumentException("Twitch did not provide an account name.");
        }
        final var events = built.getEventManager();
        events.onEvent(
                ChannelMessageEvent.class,
                event -> this.receiveMessage(event.getUser().getName(), event.getMessage()));
        events.onEvent(ChannelNoticeEvent.class, this::receiveNotice);
        events.onEvent(UserStateEvent.class, this::receiveUserState);
        events.onEvent(ChatConnectionStateEvent.class, this::connectionChanged);
        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.username = account;
            this.credential = credential;
            this.executor.execute(this::checkLogin);
            final long period = LOGIN_CHECK_PERIOD.toMinutes();
            this.executor.scheduleAtFixedRate(this::checkLogin, period, period, TimeUnit.MINUTES);
        }
        built.joinChannel(account);
    }

    private void finishBuild() {
        final boolean closedMeanwhile;
        synchronized (this) {
            this.building = false;
            closedMeanwhile = this.closed;
        }
        if (closedMeanwhile) {
            this.executor.shutdownNow();
        }
    }

    private synchronized boolean publish(final TwitchChat built) {
        this.building = false;
        if (this.closed) {
            return false;
        }
        this.client = built;
        return true;
    }

    void receiveMessage(final String sender, final String message) {
        if (!this.closed) {
            this.messages.accept(plainText(sender), plainText(message));
        }
    }

    private void receiveNotice(final ChannelNoticeEvent event) {
        synchronized (this) {
            if (!this.isOwnChannel(event.getChannel().getName())) {
                return;
            }
            final String id = event.getMsgId();
            if (id != null && id.startsWith(REFUSED_MESSAGE) && !this.isOverdueAnswer()) {
                this.underWay = null;
                this.sendNext();
            }
        }
        this.errors.accept("Twitch: " + plainText(event.getMessage()));
    }

    /**
     * Shows a sent message. Only a USERSTATE that answers a message has an id, the answer to a join
     * has none, and Twitch may repeat an answer: https://dev.twitch.tv/docs/chat/irc/
     */
    private void receiveUserState(final UserStateEvent event) {
        final Optional<String> id = event.getMessageEvent().getMessageId();
        final Optional<String> nonce = event.getMessageEvent().getNonce();
        final String sender;
        final String accepted;
        synchronized (this) {
            if (id.isEmpty()
                    || !this.isOwnChannel(event.getChannel().getName())
                    || !this.acceptedIds.add(id.get())) {
                return;
            }
            if (this.underWay == null
                    || (nonce.isPresent()
                            ? !nonce.get().equals(this.underWay.nonce())
                            : this.isOverdueAnswer())) {
                return;
            }
            sender = this.username;
            accepted = this.underWay.text();
            this.underWay = null;
            this.sendNext();
        }
        this.messages.accept(plainText(sender), plainText(accepted));
    }

    private void answerTimedOut(final Outgoing message) {
        synchronized (this) {
            if (this.closed || this.underWay != message) {
                return;
            }
            this.underWay = null;
            this.overdueAnswers++;
            this.sendNext();
        }
        this.errors.accept(NOT_CONFIRMED);
    }

    /** An answer that names no message may belong to one that was given up. */
    private boolean isOverdueAnswer() {
        if (this.overdueAnswers == 0) {
            return false;
        }
        this.overdueAnswers--;
        return true;
    }

    private void sendNext() {
        while (this.underWay == null && !this.waiting.isEmpty()) {
            if (!this.submit(this.waiting.poll())) {
                this.errors.accept(NOT_SENT);
            }
        }
    }

    private boolean submit(final String message) {
        final Outgoing outgoing = new Outgoing(UUID.randomUUID().toString(), message);
        try {
            if (!this.client.sendMessage(this.username, message, outgoing.nonce(), null)) {
                return false;
            }
        } catch (RuntimeException exception) {
            return false;
        }
        this.underWay = outgoing;
        this.executor.schedule(
                () -> this.answerTimedOut(outgoing), ANSWER_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        return true;
    }

    private boolean isOwnChannel(final String channel) {
        return !this.closed && this.username != null && this.username.equalsIgnoreCase(channel);
    }

    private void connectionChanged(final ChatConnectionStateEvent event) {
        if (event.getState() != WebsocketConnectionState.CONNECTED) {
            this.connectionEnded();
            return;
        }
        synchronized (this) {
            if (this.closed || this.credential == null) {
                return;
            }
            // After failed reconnects twitch4j logs in anonymously when it finds the token
            // invalid (TwitchChat.java:351-354), so a connection says nothing about the login.
            this.loginConfirmed = false;
            this.executor.execute(this::checkLogin);
        }
    }

    /** A new connection does not answer what went out on the old one. */
    private void connectionEnded() {
        final boolean unconfirmed;
        final boolean unsent;
        synchronized (this) {
            if (this.closed) {
                return;
            }
            unconfirmed = this.underWay != null;
            unsent = !this.waiting.isEmpty();
            this.underWay = null;
            this.waiting.clear();
            this.overdueAnswers = 0;
        }
        if (unconfirmed) {
            this.errors.accept(NOT_CONFIRMED);
        }
        if (unsent) {
            this.errors.accept(NOT_SENT);
        }
    }

    void checkLogin() {
        final OAuth2Credential checked;
        TwitchChat reconnecting = null;
        synchronized (this) {
            if (this.closed || this.credential == null) {
                return;
            }
            checked = this.credential;
            // A renewal that landed while a connection was being made cannot reconnect during it:
            // twitch4j sends the rest of that socket's handshake through the connection, which by
            // then carries the new one (TwitchChat.java:476-486, WebsocketConnection.java:305-311).
            // Its CONNECTED event lands here after the handshake, so the reconnect happens here.
            if (this.renewedDuringConnect
                    && this.client != null
                    && this.client.getState() == WebsocketConnectionState.CONNECTED) {
                this.renewedDuringConnect = false;
                reconnecting = this.client;
            }
        }
        if (reconnecting != null) {
            this.reconnectWithRenewedLogin(reconnecting);
            return;
        }
        // Empty means Twitch could not be asked (TwitchLogin.isCredentialValid), so the next check
        // asks again.
        if (this.loginCheck.apply(checked).orElse(true)) {
            this.confirmLogin(checked);
            return;
        }
        // Each refresh spends the refresh token and returns a new one, so two threads renewing the
        // same login would break it:
        // https://dev.twitch.tv/docs/authentication/refresh-tokens/
        if (!this.renewing.compareAndSet(false, true)) {
            return;
        }
        try {
            this.renewLogin(checked);
        } finally {
            this.renewing.set(false);
        }
    }

    private synchronized void confirmLogin(final OAuth2Credential checked) {
        if (!this.closed && this.credential == checked) {
            this.loginConfirmed = true;
        }
    }

    /** Renews the login once: a refusal asks for a new login, an unclear answer waits. */
    private void renewLogin(final OAuth2Credential checked) {
        Renewal renewal;
        try {
            renewal = this.renewal.apply(checked);
        } catch (RuntimeException exception) {
            renewal = Renewal.UNKNOWN;
        }
        Runnable expired = null;
        TwitchChat reconnecting = null;
        synchronized (this) {
            if (this.closed || this.credential != checked) {
                return;
            }
            switch (renewal.outcome()) {
                case RENEWED -> {
                    checked.updateCredential(renewal.credential());
                    // twitch4j decides per connection whether to log in or to go anonymous, and it
                    // reads the credential while the socket is still CONNECTING
                    // (WebsocketConnection.java:54-55), so a renewal that lands during a connect
                    // waits for that connect to finish before it reconnects the chat.
                    final WebsocketConnectionState state =
                            this.client == null ? null : this.client.getState();
                    this.renewedDuringConnect = state == WebsocketConnectionState.CONNECTING;
                    this.loginConfirmed = !this.renewedDuringConnect;
                    if (state == WebsocketConnectionState.CONNECTED) {
                        reconnecting = this.client;
                    }
                }
                case REFUSED -> {
                    this.loginConfirmed = false;
                    expired = this.loginExpired;
                    this.loginExpired = null;
                }
                case UNKNOWN -> this.loginConfirmed = false;
            }
        }
        if (reconnecting != null) {
            this.reconnectWithRenewedLogin(reconnecting);
            return;
        }
        if (renewal.outcome() == Renewal.EnumOutcome.RENEWED) {
            SimpleTwitchChat.LOGGER.info("Twitch login renewed.");
            return;
        }
        if (renewal.outcome() == Renewal.EnumOutcome.UNKNOWN) {
            SimpleTwitchChat.LOGGER.warn(
                    "The Twitch login could not be renewed, so the next check asks again.");
            return;
        }
        SimpleTwitchChat.LOGGER.warn("The Twitch login could not be renewed.");
        if (expired != null) {
            expired.run();
        }
    }

    private void reconnectWithRenewedLogin(final TwitchChat chat) {
        SimpleTwitchChat.LOGGER.info("Twitch login renewed, reconnecting the chat with it.");
        this.reconnect(chat);
    }

    private void reconnect(final TwitchChat chat) {
        try {
            chat.reconnect();
        } catch (RuntimeException exception) {
            SimpleTwitchChat.LOGGER.warn(
                    "Reconnecting Twitch chat after a renewal failed.", exception);
        }
    }

    private void connectionGaveUp() {
        final Runnable lost;
        synchronized (this) {
            if (this.closed || this.connectionLost == null) {
                return;
            }
            lost = this.connectionLost;
            this.connectionLost = null;
            // Called from inside WebsocketConnection.connect and its disconnect handler, while
            // closing the bot closes that same connection.
            this.executor.execute(lost);
        }
    }

    public synchronized boolean sendChatMessage(final String message) {
        if (this.closed || this.client == null || this.username == null) {
            this.errors.accept(NOT_AUTHORISED);
            return false;
        }
        if (this.client.getState() != WebsocketConnectionState.CONNECTED
                || !this.client.isChannelJoined(this.username)
                || !this.loginConfirmed) {
            this.errors.accept(NOT_CONNECTED);
            return false;
        }
        if (this.underWay != null) {
            this.waiting.add(message);
            return true;
        }
        if (!this.submit(message)) {
            this.errors.accept(NOT_SENT);
            return false;
        }
        return true;
    }

    public void close() {
        final TwitchChat previous;
        final boolean stopExecutor;
        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            this.username = null;
            this.credential = null;
            previous = this.client;
            this.client = null;
            // A connection still being built finishes on its own thread, then closes itself
            // and stops the executor (start).
            stopExecutor = !this.building;
        }
        // TwitchChat.close waits for the connection's lock, which a reconnect holds through each
        // connect attempt and backoff sleep (WebsocketConnection.connect, reconnect, disconnect),
        // for minutes during an outage. Quitting and /regenerateauthurl run this on the client
        // thread, so the transport closes on a thread of its own. `closed` already stops this bot
        // from showing or sending messages.
        Thread.ofPlatform()
                .name("t4j-bot-close")
                .daemon(true)
                .start(() -> this.closeResources(previous, stopExecutor));
    }

    private void closeResources(final TwitchChat previous, final boolean stopExecutor) {
        if (previous != null) {
            this.reportCloseFailure(previous::close);
        }
        this.reportCloseFailure(
                () -> {
                    this.controller.close();
                    SimpleTwitchChat.LOGGER.info("Twitch device authorisation controller closed.");
                });
        if (stopExecutor) {
            this.executor.shutdownNow();
            SimpleTwitchChat.LOGGER.info(
                    "Twitch bot executor shutdown requested: {}.", this.executor.isShutdown());
        }
    }

    private void reportCloseFailure(final Runnable step) {
        try {
            step.run();
        } catch (RuntimeException exception) {
            SimpleTwitchChat.LOGGER.warn(CLOSE_FAILED, exception);
            this.errors.accept(CLOSE_FAILED);
        }
    }

    // The client renders section-sign codes inside literal text (SubStringSource.java:71), and
    // Twitch text comes from viewers. Vanilla refuses these codes in player chat
    // (ServerGamePacketListenerImpl.java:1714-1716, StringUtil.java:62-63).
    static String plainText(final String text) {
        return StringUtil.filterText(ChatFormatting.stripFormatting(text));
    }

    private static void appendTwitchMessage(final String username, final String message) {
        appendClientMessage(
                Component.empty()
                        .append(
                                Component.literal("[%s] ".formatted(username))
                                        .withColor(TWITCH_NAME_COLOUR))
                        .append(message));
    }

    static void appendError(final String message) {
        appendClientMessage(FeedbackUtils.labelled(Component.literal(message), ChatFormatting.RED));
    }

    private static void appendClientMessage(final Component message) {
        final Minecraft client = Minecraft.getInstance();
        client.execute(
                () -> {
                    if (client.player != null) {
                        client.player.sendSystemMessage(message);
                    }
                });
    }

    private record Outgoing(String nonce, String text) {}

    private static final class ConnectionBackoff implements IBackoffStrategy {
        private final IBackoffStrategy delegate = ExponentialBackoffStrategy.builder().build();
        private final Runnable gaveUp;
        private volatile boolean firstConnectionDone;

        ConnectionBackoff(final Runnable gaveUp) {
            this.gaveUp = gaveUp;
        }

        void firstConnectionDone() {
            this.firstConnectionDone = true;
        }

        @Override
        public long get() {
            final long delay = this.delegate.get();
            if (!this.firstConnectionDone && this.delegate.getFailures() > CONNECTION_RETRIES) {
                this.gaveUp.run();
                return -1;
            }
            return delay;
        }

        @Override
        public void reset() {
            this.delegate.reset();
        }

        @Override
        public int getFailures() {
            return this.delegate.getFailures();
        }
    }
}
