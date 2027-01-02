package io.github.brainage04.simpletwitchchat.twitch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.philippheuer.credentialmanager.authcontroller.DeviceFlowController;
import com.github.philippheuer.credentialmanager.domain.DeviceAuthorization;
import com.github.philippheuer.credentialmanager.domain.DeviceTokenResponse;
import com.github.philippheuer.credentialmanager.domain.OAuth2Credential;
import com.github.twitch4j.chat.TwitchChat;
import com.github.twitch4j.chat.TwitchChatBuilder;
import com.github.twitch4j.chat.events.ChatConnectionStateEvent;
import com.github.twitch4j.chat.events.channel.ChannelMessageActionEvent;
import com.github.twitch4j.chat.events.channel.ChannelMessageEvent;
import com.github.twitch4j.chat.events.channel.ChannelNoticeEvent;
import com.github.twitch4j.chat.events.channel.IRCMessageEvent;
import com.github.twitch4j.chat.events.channel.UserStateEvent;
import com.github.twitch4j.client.websocket.domain.WebsocketConnectionState;
import com.github.twitch4j.util.IBackoffStrategy;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RunnableScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

class BotTest {
    private final TwitchChat client = mock(TwitchChat.class, RETURNS_DEEP_STUBS);
    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1);
    private final List<String> messages = new CopyOnWriteArrayList<>();
    private final List<String> errors = new CopyOnWriteArrayList<>();
    private final List<String> sessionEvents = new CopyOnWriteArrayList<>();
    private final Map<Class<?>, Consumer<Object>> listeners = new HashMap<>();
    private final AtomicReference<Optional<Boolean>> loginValid =
            new AtomicReference<>(Optional.of(true));
    private final AtomicReference<Renewal> renewalAnswer = new AtomicReference<>(Renewal.REFUSED);
    private final List<OAuth2Credential> renewals = new CopyOnWriteArrayList<>();
    private final Bot bot =
            new Bot(
                    this.executor,
                    null,
                    (token, backoff) -> this.client,
                    token -> this.loginValid.get(),
                    this::renew,
                    message -> this.messages.add(message.sender() + ": " + message.text()),
                    this.errors::add);

    @BeforeEach
    void captureListeners() {
        capture(this.client, this.listeners);
    }

    private static void capture(
            final TwitchChat chat, final Map<Class<?>, Consumer<Object>> listeners) {
        final var events = chat.getEventManager();
        doAnswer(
                        invocation -> {
                            listeners.put(invocation.getArgument(0), invocation.getArgument(1));
                            return null;
                        })
                .when(events)
                .onEvent(
                        ArgumentMatchers.<Class<Object>>any(),
                        ArgumentMatchers.<Consumer<Object>>any());
    }

    private OAuth2Credential token() {
        final OAuth2Credential token = mock(OAuth2Credential.class);
        when(token.getUserName()).thenReturn("streamer");
        return token;
    }

    private Renewal renew(final OAuth2Credential credential) {
        this.renewals.add(credential);
        return this.renewalAnswer.get();
    }

    private void start() {
        this.startWith(this.token());
    }

    private void startWith(final OAuth2Credential credential) {
        this.bot.start(
                credential,
                () -> this.sessionEvents.add("connection lost"),
                () -> this.sessionEvents.add("login expired"));
        when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
        when(this.client.isChannelJoined("streamer")).thenReturn(true);
        when(this.client.sendMessage(any(), any(), any(), any())).thenReturn(true);
        this.runQueuedTasks();
    }

    private static OAuth2Credential liveLogin(final String accessToken, final String refreshToken) {
        return new OAuth2Credential(
                "twitch", accessToken, refreshToken, null, "streamer", 3600, List.of());
    }

    private void runQueuedTasks() {
        try {
            this.executor.submit(() -> {}).get(2, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private void fire(final Class<?> type, final Object event) {
        this.listeners.get(type).accept(event);
    }

    @AfterEach
    void close() {
        this.bot.close();
    }

    @Test
    void joinsOnAuthorizationBeforeFirstSendAndReceivesMessages() {
        this.start();
        verify(this.client).joinChannel("streamer");
        final ChannelMessageEvent event = mock(ChannelMessageEvent.class, RETURNS_DEEP_STUBS);
        when(event.getUser().getName()).thenReturn("viewer");
        when(event.getMessage()).thenReturn("hello");
        this.fire(ChannelMessageEvent.class, event);
        assertEquals(List.of("viewer: hello"), this.messages);
    }

    @Test
    void actionMessagesAreShownLikeChatMessages() {
        this.start();
        final ChannelMessageActionEvent event =
                mock(ChannelMessageActionEvent.class, RETURNS_DEEP_STUBS);
        when(event.getUser().getName()).thenReturn("viewer");
        when(event.getMessage()).thenReturn("waves");
        this.fire(ChannelMessageActionEvent.class, event);
        assertEquals(List.of("viewer: waves"), this.messages);
    }

    @Test
    void messagesCarryTheBadgesThatTwitchNames() {
        final List<TwitchMessage> shown = new CopyOnWriteArrayList<>();
        final Map<Class<?>, Consumer<Object>> heard = new HashMap<>();
        final TwitchChat chat = mock(TwitchChat.class, RETURNS_DEEP_STUBS);
        capture(chat, heard);
        when(chat.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
        when(chat.isChannelJoined("streamer")).thenReturn(true);
        when(chat.sendMessage(any(), any(), any(), any())).thenReturn(true);
        final Bot badged =
                new Bot(
                        this.executor,
                        null,
                        (token, backoff) -> chat,
                        token -> Optional.of(true),
                        this::renew,
                        shown::add,
                        this.errors::add);
        badged.start(this.token(), () -> {}, () -> {});
        this.runQueuedTasks();

        final ChannelMessageEvent viewer = mock(ChannelMessageEvent.class, RETURNS_DEEP_STUBS);
        when(viewer.getUser().getName()).thenReturn("viewer");
        when(viewer.getMessage()).thenReturn("hi");
        when(viewer.getMessageEvent().getBadges())
                .thenReturn(Map.of("founder", "0", "premium", "1", "moderator", "1"));
        when(viewer.getMessageEvent().getSubscriptionTier()).thenReturn(OptionalInt.empty());
        when(viewer.getMessageEvent().getSubscriberMonths()).thenReturn(OptionalInt.of(16));
        heard.get(ChannelMessageEvent.class).accept(viewer);

        assertTrue(badged.sendChatMessage("hello"));
        final UserStateEvent own = mock(UserStateEvent.class, RETURNS_DEEP_STUBS);
        when(own.getChannel().getName()).thenReturn("streamer");
        when(own.getMessageEvent().getMessageId()).thenReturn(Optional.of("id"));
        when(own.getMessageEvent().getNonce()).thenReturn(Optional.empty());
        when(own.getMessageEvent().getBadges()).thenReturn(Map.of("broadcaster", "1"));
        heard.get(UserStateEvent.class).accept(own);

        assertEquals(
                List.of(
                        new TwitchMessage(
                                List.of(
                                        new TwitchBadge(EnumTwitchBadge.MODERATOR, "Moderator"),
                                        new TwitchBadge(
                                                EnumTwitchBadge.SUBSCRIBER, "Founder (16 months)")),
                                "viewer",
                                "hi"),
                        new TwitchMessage(
                                List.of(
                                        new TwitchBadge(
                                                EnumTwitchBadge.BROADCASTER, "Broadcaster")),
                                "streamer",
                                "hello")),
                shown);
        badged.close();
    }

    @ParameterizedTest
    @CsvSource({
        "subscriber/12, 1, 16, Subscriber (16 months)",
        "subscriber/0, 1, 1, Subscriber (1 month)",
        "subscriber/2012, 2, 14, Tier 2 Subscriber (14 months)",
        "subscriber/3006, 3,, Tier 3 Subscriber",
        "founder/0,, 30, Founder (30 months)",
        "vip/1,,, VIP",
        "moderator/1,,, Moderator",
        "lead_moderator/1,,, Lead Moderator",
    })
    void aBadgeTellsAsMuchAsTwitchSends(
            final String badge, final Integer tier, final Integer months, final String label) {
        final IRCMessageEvent message = mock(IRCMessageEvent.class);
        final String[] tag = badge.split("/");
        when(message.getBadges()).thenReturn(Map.of(tag[0], tag[1]));
        when(message.getSubscriptionTier()).thenReturn(optional(tier));
        when(message.getSubscriberMonths()).thenReturn(optional(months));
        assertEquals(
                List.of(label), TwitchBadge.of(message).stream().map(TwitchBadge::label).toList());
    }

    private static OptionalInt optional(final Integer value) {
        return value == null ? OptionalInt.empty() : OptionalInt.of(value);
    }

    @Test
    void sendsAndEchoesOneMessageWithoutRejoining() {
        this.start();
        assertTrue(this.bot.sendChatMessage("hello"));
        verify(this.client).sendMessage(eq("streamer"), eq("hello"), any(), any());
        verify(this.client).joinChannel("streamer");
        this.twitchAccepts();
        assertEquals(List.of("streamer: hello"), this.messages);
        assertTrue(this.errors.isEmpty());
    }

    @Test
    void onlyMessagesThatTwitchAcceptsAreShown() {
        this.start();
        assertTrue(this.bot.sendChatMessage("one"));
        assertTrue(this.bot.sendChatMessage("one"));
        assertTrue(this.bot.sendChatMessage("two"));
        assertTrue(this.messages.isEmpty());
        this.twitchAccepts();
        this.twitchNotices("msg_duplicate", "Your message is identical.");
        this.twitchNotices("slow_on", "This room is now in slow mode.");
        this.twitchAccepts();
        assertEquals(List.of("streamer: one", "streamer: two"), this.messages);
        assertEquals(
                List.of(
                        "Twitch: Your message is identical.",
                        "Twitch: This room is now in slow mode."),
                this.errors);
    }

    @Test
    void acceptedMessageIsShownBeforeTheNextOneIsSent() {
        this.start();
        final List<List<String>> shownWhenSecondWasSent = new CopyOnWriteArrayList<>();
        when(this.client.sendMessage(eq("streamer"), eq("second"), any(), any()))
                .thenAnswer(
                        invocation -> {
                            shownWhenSecondWasSent.add(List.copyOf(this.messages));
                            return true;
                        });
        assertTrue(this.bot.sendChatMessage("first"));
        assertTrue(this.bot.sendChatMessage("second"));
        this.twitchAnswers(Optional.of("first id"), Optional.empty());
        assertEquals(List.of(List.of("streamer: first")), shownWhenSecondWasSent);
        assertEquals(List.of("streamer: first"), this.messages);
    }

    @Test
    void refusalReasonIsShownBeforeTheNextMessageIsTried() {
        this.start();
        assertTrue(this.bot.sendChatMessage("first"));
        assertTrue(this.bot.sendChatMessage("second"));
        when(this.client.sendMessage(eq("streamer"), eq("second"), any(), any())).thenReturn(false);
        this.twitchNotices("msg_duplicate", "Your message is identical.");
        verify(this.client).sendMessage(eq("streamer"), eq("second"), any(), any());
        assertEquals(List.of("Twitch: Your message is identical.", Bot.NOT_SENT), this.errors);
    }

    @Test
    void oneMessageIsUnderWayAtATimeAndEachAnswerCountsOnce() {
        this.start();
        assertTrue(this.bot.sendChatMessage("first"));
        assertTrue(this.bot.sendChatMessage("second"));
        verify(this.client, never()).sendMessage(any(), eq("second"), any(), any());
        this.twitchAnswers(Optional.of("other"), Optional.of("another message"));
        assertTrue(this.messages.isEmpty());
        this.twitchAnswers(Optional.of("id"), Optional.empty());
        this.twitchAnswers(Optional.of("id"), Optional.empty());
        verify(this.client).sendMessage(any(), eq("second"), any(), any());
        assertEquals(List.of("streamer: first"), this.messages);
        this.twitchNotices("msg_duplicate", "Your message is identical.");
        this.twitchAccepts();
        assertEquals(List.of("streamer: first"), this.messages);

        assertTrue(this.bot.sendChatMessage("third"));
        final ArgumentCaptor<String> nonce = ArgumentCaptor.forClass(String.class);
        verify(this.client).sendMessage(any(), eq("third"), nonce.capture(), any());
        this.twitchAnswers(Optional.of("id"), Optional.empty()); // repeats the first answer
        assertEquals(List.of("streamer: first"), this.messages);
        this.twitchAnswers(Optional.of("third id"), Optional.of(nonce.getValue()));
        assertEquals(List.of("streamer: first", "streamer: third"), this.messages);
    }

    @Test
    void messageFromAnEndedConnectionIsReportedAndNotShownByTheNextJoin() {
        this.start();
        assertTrue(this.bot.sendChatMessage("lost"));
        assertTrue(this.bot.sendChatMessage("waiting"));
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTED,
                        WebsocketConnectionState.LOST,
                        this.client));
        assertEquals(List.of(Bot.NOT_CONFIRMED), this.errors);
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        this.twitchAnswers(Optional.empty(), Optional.empty()); // the join
        assertTrue(this.messages.isEmpty());
        this.twitchAccepts();
        assertEquals(List.of("streamer: waiting"), this.messages);
    }

    @Test
    void successfulCheckFromAnEndedConnectionCannotResumeSending() {
        final Bot checking =
                new Bot(
                        this.executor,
                        null,
                        (token, backoff) -> this.client,
                        token -> {
                            this.fire(
                                    ChatConnectionStateEvent.class,
                                    new ChatConnectionStateEvent(
                                            WebsocketConnectionState.CONNECTED,
                                            WebsocketConnectionState.LOST,
                                            this.client));
                            return Optional.of(true);
                        },
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        try {
            when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
            when(this.client.isChannelJoined("streamer")).thenReturn(true);
            when(this.client.sendMessage(any(), any(), any(), any())).thenReturn(true);
            checking.start(this.token(), () -> {}, () -> {});
            this.runQueuedTasks();
            assertFalse(checking.sendChatMessage("too early"));
            verify(this.client, never()).sendMessage(any(), any(), any(), any());
            assertEquals(List.of(Bot.NOT_CONNECTED), this.errors);
        } finally {
            checking.close();
        }
    }

    @Test
    void disconnectingRevokesLoginConfirmation() {
        this.start();
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTED,
                        WebsocketConnectionState.LOST,
                        this.client));
        assertFalse(this.bot.sendChatMessage("too early"));
        verify(this.client, never()).sendMessage(eq("streamer"), eq("too early"), any(), any());
        assertTrue(this.errors.getFirst().contains("not connected"));
    }

    @Test
    void waitingMessagesStayUnsentWhileDisconnectedAndWhenTheLoginIsRefused() {
        this.start();
        assertTrue(this.bot.sendChatMessage("lost"));
        assertTrue(this.bot.sendChatMessage("waiting"));
        when(this.client.getState()).thenReturn(WebsocketConnectionState.LOST);
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTED,
                        WebsocketConnectionState.LOST,
                        this.client));
        this.bot.checkLogin();
        when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.REFUSED);
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        verify(this.client, never()).sendMessage(any(), eq("waiting"), any(), any());
        assertEquals(List.of(Bot.NOT_CONFIRMED, Bot.NOT_SENT), this.errors);
        assertEquals(List.of("login expired"), this.sessionEvents);
    }

    @Test
    void timeoutDoesNotReconnectAfterTheBotHasClosed() throws Exception {
        final ScheduledThreadPoolExecutor localExecutor = new ScheduledThreadPoolExecutor(1);
        final Bot[] holder = new Bot[1];
        final Bot checking =
                new Bot(
                        localExecutor,
                        null,
                        (token, backoff) -> this.client,
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        message -> {
                            this.errors.add(message);
                            if (Bot.NOT_CONFIRMED.equals(message)) {
                                holder[0].close();
                            }
                        });
        holder[0] = checking;
        try {
            when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
            when(this.client.isChannelJoined("streamer")).thenReturn(true);
            when(this.client.sendMessage(any(), any(), any(), any())).thenReturn(true);
            checking.start(this.token(), () -> {}, () -> {});
            localExecutor.submit(() -> {}).get(2, TimeUnit.SECONDS);
            assertTrue(checking.sendChatMessage("lost"));
            final RunnableScheduledFuture<?> timeout =
                    (RunnableScheduledFuture<?>)
                            localExecutor.getQueue().stream()
                                    .filter(
                                            task ->
                                                    task
                                                                    instanceof
                                                                    RunnableScheduledFuture<?>
                                                                            future
                                                            && !future.isPeriodic())
                                    .findFirst()
                                    .orElseThrow();
            timeout.run();
            verify(this.client, never()).reconnect();
            verify(this.client, timeout(2000)).close();
            assertEquals(List.of(Bot.NOT_CONFIRMED), this.errors);
        } finally {
            checking.close();
            assertTrue(localExecutor.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void messageThatTwitchNeverAnswersIsReported() throws Exception {
        this.start();
        assertTrue(this.bot.sendChatMessage("lost"));
        assertTrue(this.bot.sendChatMessage("next"));
        assertTrue(this.bot.sendChatMessage("last"));
        final RunnableScheduledFuture<?> timeout =
                (RunnableScheduledFuture<?>)
                        this.executor.getQueue().stream()
                                .filter(
                                        task ->
                                                task instanceof RunnableScheduledFuture<?> future
                                                        && !future.isPeriodic())
                                .findFirst()
                                .orElseThrow();
        assertTrue(timeout.getDelay(TimeUnit.SECONDS) <= Bot.ANSWER_TIMEOUT.toSeconds());
        timeout.run();
        verify(this.client).reconnect();
        assertFalse(this.bot.sendChatMessage("too early"));
        this.twitchAccepts(); // the late answer
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        assertTrue(this.messages.isEmpty());
        this.twitchAccepts();
        this.twitchAccepts();
        assertEquals(List.of("streamer: next", "streamer: last"), this.messages);
        assertEquals(List.of(Bot.NOT_CONFIRMED, Bot.NOT_CONNECTED), this.errors);
    }

    private void twitchAccepts() {
        twitchAccepts(this.listeners);
    }

    private static void twitchAccepts(final Map<Class<?>, Consumer<Object>> listeners) {
        twitchAnswers(listeners, Optional.of(UUID.randomUUID().toString()), Optional.empty());
    }

    private void twitchAnswers(final Optional<String> id, final Optional<String> nonce) {
        twitchAnswers(this.listeners, id, nonce);
    }

    private static void twitchAnswers(
            final Map<Class<?>, Consumer<Object>> listeners,
            final Optional<String> id,
            final Optional<String> nonce) {
        final UserStateEvent event = mock(UserStateEvent.class, RETURNS_DEEP_STUBS);
        when(event.getChannel().getName()).thenReturn("streamer");
        when(event.getMessageEvent().getMessageId()).thenReturn(id);
        when(event.getMessageEvent().getNonce()).thenReturn(nonce);
        listeners.get(UserStateEvent.class).accept(event);
    }

    private void twitchNotices(final String id, final String text) {
        final ChannelNoticeEvent event = mock(ChannelNoticeEvent.class, RETURNS_DEEP_STUBS);
        when(event.getChannel().getName()).thenReturn("streamer");
        when(event.getMsgId()).thenReturn(id);
        when(event.getMessage()).thenReturn(text);
        this.fire(ChannelNoticeEvent.class, event);
    }

    @Test
    void messageTwitchDoesNotQueueIsReportedAndNotEchoed() {
        this.start();
        when(this.client.sendMessage(eq("streamer"), eq("lost"), any(), any())).thenReturn(false);
        assertFalse(this.bot.sendChatMessage("lost"));
        assertTrue(this.messages.isEmpty());
        assertEquals(List.of(Bot.NOT_SENT), this.errors);
    }

    @Test
    void twitchNoticesForTheOwnChannelAreShown() {
        this.start();
        final ChannelNoticeEvent own = mock(ChannelNoticeEvent.class, RETURNS_DEEP_STUBS);
        when(own.getChannel().getName()).thenReturn("streamer");
        when(own.getMessage()).thenReturn("§cYour message was not sent because it is identical.");
        final ChannelNoticeEvent other = mock(ChannelNoticeEvent.class, RETURNS_DEEP_STUBS);
        when(other.getChannel().getName()).thenReturn("someone");
        when(other.getMessage()).thenReturn("elsewhere");
        this.fire(ChannelNoticeEvent.class, own);
        this.fire(ChannelNoticeEvent.class, other);
        assertEquals(
                List.of("Twitch: Your message was not sent because it is identical."), this.errors);
    }

    @Test
    void formattingCodesFromTwitchAreNotRendered() {
        this.start();
        this.bot.receiveMessage(List.of(), "vie§kwer", "§kx§r§ehi §");
        assertTrue(this.bot.sendChatMessage("§cred"));
        this.twitchAccepts();
        assertEquals(List.of("viewer: xhi ", "streamer: red"), this.messages);
    }

    @Test
    void missingTwitchTextIsTreatedAsEmpty() {
        this.start();
        this.bot.receiveMessage(List.of(), null, null);
        final ChannelNoticeEvent notice = mock(ChannelNoticeEvent.class, RETURNS_DEEP_STUBS);
        when(notice.getChannel().getName()).thenReturn("streamer");
        when(notice.getMessage()).thenReturn(null);
        this.fire(ChannelNoticeEvent.class, notice);
        assertEquals(List.of(": "), this.messages);
        assertEquals(List.of("Twitch: "), this.errors);
    }

    @ParameterizedTest
    @EnumSource(
            value = WebsocketConnectionState.class,
            names = {"DISCONNECTED", "RECONNECTING", "LOST"})
    void disconnectedMessagesAreRejectedAndNotEchoed(final WebsocketConnectionState state) {
        this.start();
        when(this.client.getState()).thenReturn(state);
        assertFalse(this.bot.sendChatMessage("lost"));
        verify(this.client, never()).sendMessage(eq("streamer"), eq("lost"), any(), any());
        assertTrue(this.messages.isEmpty());
        assertTrue(this.errors.getFirst().contains("not connected"));
    }

    @Test
    void connectedButUnjoinedMessagesAreRejectedAndNotEchoed() {
        this.start();
        when(this.client.isChannelJoined("streamer")).thenReturn(false);
        assertFalse(this.bot.sendChatMessage("lost"));
        verify(this.client, never()).sendMessage(eq("streamer"), eq("lost"), any(), any());
        assertTrue(this.messages.isEmpty());
        assertTrue(this.errors.getFirst().contains("not connected"));
    }

    @Test
    void unauthorizedMessagesAreRejected() {
        assertFalse(this.bot.sendChatMessage("lost"));
        assertTrue(this.errors.getFirst().contains("not authorized"));
        verify(this.client, never()).sendMessage(any(), any(), any(), any());
    }

    @Test
    void sendFailureIsNotEchoedAsSuccess() {
        this.start();
        doThrow(new IllegalStateException("offline"))
                .when(this.client)
                .sendMessage(eq("streamer"), eq("lost"), any(), any());
        assertFalse(this.bot.sendChatMessage("lost"));
        assertTrue(this.messages.isEmpty());
        assertTrue(this.errors.getFirst().contains("Could not send"));
    }

    @Test
    void reconnectChecksTheLoginBeforeSendingAgain() {
        this.start();
        this.loginValid.set(Optional.of(false));
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        assertEquals(List.of("login expired"), this.sessionEvents);
        assertFalse(this.bot.sendChatMessage("anonymous"));
        verify(this.client, never()).sendMessage(eq("streamer"), eq("anonymous"), any(), any());
    }

    @Test
    void loginThatTwitchCannotCheckKeepsChatUsable() {
        this.start();
        this.loginValid.set(Optional.empty());
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        assertTrue(this.sessionEvents.isEmpty());
        assertTrue(this.renewals.isEmpty(), "a login Twitch cannot check must not be renewed");
        assertTrue(this.bot.sendChatMessage("hello"));
        this.loginValid.set(Optional.of(false));
        this.bot.checkLogin();
        assertEquals(List.of("login expired"), this.sessionEvents);
    }

    @Test
    void expiredLoginIsRenewedAndSendingContinues() {
        final OAuth2Credential login = liveLogin("expired", "refresh-one");
        this.startWith(login);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.renewed(liveLogin("fresh", "refresh-two")));
        this.bot.checkLogin();
        assertEquals(List.of(login), this.renewals);
        assertTrue(this.sessionEvents.isEmpty());
        assertEquals("fresh", login.getAccessToken());
        assertEquals("refresh-two", login.getRefreshToken());
        assertTrue(this.bot.sendChatMessage("hello"));
        assertTrue(this.errors.isEmpty());
    }

    @Test
    void failedRenewalFallsBackToANewLoginLink() {
        final OAuth2Credential login = liveLogin("expired", "refresh-spent");
        this.startWith(login);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.REFUSED);
        this.bot.checkLogin();
        this.bot.checkLogin();
        assertEquals(List.of("login expired"), this.sessionEvents);
        assertEquals("expired", login.getAccessToken());
        assertFalse(this.bot.sendChatMessage("lost"));
        verify(this.client, never()).sendMessage(eq("streamer"), eq("lost"), any(), any());
        verify(this.client, never()).reconnect();
        assertTrue(this.messages.isEmpty());
        assertEquals(List.of(Bot.NOT_CONNECTED), this.errors);
    }

    @Test
    void renewedLoginReconnectsTheAnonymousSession() {
        final OAuth2Credential login = liveLogin("expired", "refresh-one");
        this.startWith(login);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.renewed(liveLogin("fresh", "refresh-two")));
        // twitch4j has just reconnected, which is when it drops to anonymous if the token expired.
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        assertEquals("fresh", login.getAccessToken());
        verify(this.client).reconnect();
        assertTrue(this.bot.sendChatMessage("hello"));
    }

    @Test
    void renewalDuringAConnectReconnectsWhenThatConnectFinishes() {
        final OAuth2Credential login = liveLogin("expired", "refresh-one");
        this.startWith(login);
        // twitch4j reads the credential and picks login or anonymous inside onConnected, while
        // the state is still CONNECTING (WebsocketConnection.java:54-55).
        when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTING);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.renewed(liveLogin("fresh", "refresh-two")));
        this.bot.checkLogin();
        assertEquals("fresh", login.getAccessToken());
        verify(this.client, never()).reconnect();
        // That connect finished and went anonymous, and the fresh token validates, so only the
        // renewal that waited for the connect can still reconnect the chat.
        this.loginValid.set(Optional.of(true));
        when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        verify(this.client).reconnect();
    }

    @Test
    void connectionThatEndsWhileRenewingDoesNotReconnectTheNextOne() {
        final OAuth2Credential login = liveLogin("expired", "refresh-one");
        this.startWith(login);
        when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTING);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.renewed(liveLogin("fresh", "refresh-two")));
        this.bot.checkLogin();
        verify(this.client, never()).reconnect();
        when(this.client.getState()).thenReturn(WebsocketConnectionState.LOST);
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.LOST,
                        this.client));
        this.loginValid.set(Optional.of(true));
        when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
        this.fire(
                ChatConnectionStateEvent.class,
                new ChatConnectionStateEvent(
                        WebsocketConnectionState.CONNECTING,
                        WebsocketConnectionState.CONNECTED,
                        this.client));
        this.runQueuedTasks();
        verify(this.client, never()).reconnect();
        assertTrue(this.bot.sendChatMessage("hello"));
    }

    @Test
    void renewalWithoutAConnectionLeavesReconnectingToTheLibrary() {
        final OAuth2Credential login = liveLogin("expired", "refresh-one");
        this.startWith(login);
        when(this.client.getState()).thenReturn(WebsocketConnectionState.RECONNECTING);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.renewed(liveLogin("fresh", "refresh-two")));
        this.bot.checkLogin();
        assertEquals("fresh", login.getAccessToken());
        verify(this.client, never()).reconnect();
    }

    @Test
    void renewalTwitchCannotAnswerKeepsTheLoginForTheNextCheck() {
        final OAuth2Credential login = liveLogin("expired", "refresh-one");
        this.startWith(login);
        this.loginValid.set(Optional.of(false));
        this.renewalAnswer.set(Renewal.UNKNOWN);
        this.bot.checkLogin();
        assertTrue(this.sessionEvents.isEmpty(), "a 429 or a 5xx must not ask for a new login");
        verify(this.client, never()).reconnect();
        assertFalse(this.bot.sendChatMessage("lost"));
        verify(this.client, never()).sendMessage(eq("streamer"), eq("lost"), any(), any());
        assertEquals("expired", login.getAccessToken());
        this.renewalAnswer.set(Renewal.renewed(liveLogin("fresh", "refresh-two")));
        this.bot.checkLogin();
        assertEquals("fresh", login.getAccessToken());
        assertTrue(this.bot.sendChatMessage("hello"));
        assertTrue(this.sessionEvents.isEmpty());
    }

    @Test
    void loginCheckThatClosesTheBotDoesNotRenew() throws Exception {
        final ScheduledThreadPoolExecutor localExecutor = new ScheduledThreadPoolExecutor(1);
        final AtomicReference<Bot> controlled = new AtomicReference<>();
        final AtomicReference<Boolean> closeOnCheck = new AtomicReference<>(false);
        final Bot checking =
                new Bot(
                        localExecutor,
                        null,
                        (token, backoff) -> this.client,
                        token -> {
                            if (closeOnCheck.get()) {
                                controlled.get().close();
                            }
                            return this.loginValid.get();
                        },
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        controlled.set(checking);
        try {
            checking.start(this.token(), () -> {}, () -> {});
            localExecutor.submit(() -> {}).get(2, TimeUnit.SECONDS);
            this.loginValid.set(Optional.of(false));
            closeOnCheck.set(true);
            checking.checkLogin();
            assertTrue(this.renewals.isEmpty(), "a closed bot must not spend its refresh token");
        } finally {
            checking.close();
            assertTrue(localExecutor.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void staleLoginCheckDoesNotRenewAFreshLogin() throws Exception {
        final ScheduledThreadPoolExecutor localExecutor = new ScheduledThreadPoolExecutor(1);
        final OAuth2Credential login = liveLogin("expired", "refresh-one");
        final AtomicReference<Boolean> firstCheck = new AtomicReference<>(true);
        final Bot checking =
                new Bot(
                        localExecutor,
                        null,
                        (token, backoff) -> this.client,
                        token -> {
                            if (firstCheck.getAndSet(false)) {
                                token.updateCredential(liveLogin("fresh", "refresh-two"));
                                return Optional.of(false);
                            }
                            return Optional.of(true);
                        },
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        try {
            when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
            when(this.client.isChannelJoined("streamer")).thenReturn(true);
            when(this.client.sendMessage(any(), any(), any(), any())).thenReturn(true);
            checking.start(login, () -> {}, () -> {});
            localExecutor.submit(() -> {}).get(2, TimeUnit.SECONDS);
            assertTrue(this.renewals.isEmpty(), "a stale check must not refresh the new login");
            assertEquals("fresh", login.getAccessToken());
            checking.checkLogin();
            assertTrue(checking.sendChatMessage("hello"));
        } finally {
            checking.close();
            assertTrue(localExecutor.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void onlyOneRenewalRunsAtATime() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Bot renewingBot =
                new Bot(
                        this.executor,
                        null,
                        (token, backoff) -> this.client,
                        token -> Optional.of(false),
                        token -> {
                            calls.incrementAndGet();
                            entered.countDown();
                            awaitUninterruptibly(release);
                            return Renewal.renewed(liveLogin("fresh", "refresh-two"));
                        },
                        message -> this.messages.add(message.sender() + ": " + message.text()),
                        this.errors::add);
        renewingBot.start(
                liveLogin("expired", "refresh-one"),
                () -> {},
                () -> this.sessionEvents.add("login expired"));
        when(this.client.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
        when(this.client.isChannelJoined("streamer")).thenReturn(true);
        when(this.client.sendMessage(any(), any(), any(), any())).thenReturn(true);
        assertTrue(entered.await(2, TimeUnit.SECONDS), "the start-up check must renew the login");
        renewingBot.checkLogin();
        assertEquals(1, calls.get(), "a second check must not spend the refresh token again");
        release.countDown();
        this.runQueuedTasks();
        assertEquals(1, calls.get());
        assertTrue(this.sessionEvents.isEmpty());
        assertTrue(renewingBot.sendChatMessage("hello"));
        renewingBot.close();
        assertTrue(this.executor.awaitTermination(2, TimeUnit.SECONDS));
    }

    @Test
    void loginIsCheckedEveryHour() {
        this.start();
        final List<RunnableScheduledFuture<?>> periodic = new ArrayList<>();
        for (Runnable task : this.executor.getQueue()) {
            if (task instanceof RunnableScheduledFuture<?> future && future.isPeriodic()) {
                periodic.add(future);
            }
        }
        assertEquals(1, periodic.size());
        final long delay = periodic.getFirst().getDelay(TimeUnit.MINUTES);
        assertTrue(delay > 58 && delay <= 60, "first check in " + delay + " minutes");
    }

    @Test
    void connectingClientDoesNotBlockSendingOrClosing() throws Exception {
        final CountDownLatch connecting = new CountDownLatch(1);
        final CountDownLatch connected = new CountDownLatch(1);
        final Bot slow =
                new Bot(
                        this.executor,
                        null,
                        (token, backoff) -> {
                            connecting.countDown();
                            awaitUninterruptibly(connected);
                            return this.client;
                        },
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        final Thread starter =
                Thread.ofPlatform()
                        .daemon(true)
                        .start(() -> slow.start(this.token(), () -> {}, () -> {}));
        assertTrue(connecting.await(2, TimeUnit.SECONDS));
        assertTimeoutPreemptively(
                Duration.ofSeconds(1),
                () -> {
                    assertFalse(slow.sendChatMessage("early"));
                    slow.close();
                });
        assertFalse(this.executor.isShutdown());
        connected.countDown();
        starter.join(2000);
        verify(this.client).close();
        verify(this.client, never()).joinChannel(any());
        assertTrue(this.executor.isShutdown());
    }

    @Test
    void connectionThatGivesUpWhileConnectingIsReportedOnce() {
        final Bot giving =
                new Bot(
                        this.executor,
                        null,
                        (token, strategy) -> {
                            for (int attempt = 0; attempt < Bot.CONNECTION_RETRIES; attempt++) {
                                assertTrue(strategy.get() >= 0);
                            }
                            assertEquals(Bot.CONNECTION_RETRIES, strategy.getFailures());
                            this.runQueuedTasks();
                            assertTrue(this.sessionEvents.isEmpty());
                            assertTrue(strategy.get() < 0);
                            strategy.reset();
                            assertEquals(0, strategy.getFailures());
                            for (int attempt = 0; attempt <= Bot.CONNECTION_RETRIES; attempt++) {
                                strategy.get();
                            }
                            return this.client;
                        },
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        giving.start(this.token(), () -> this.sessionEvents.add("connection lost"), () -> {});
        this.runQueuedTasks();
        assertEquals(List.of("connection lost"), this.sessionEvents);
        giving.close();
    }

    @Test
    void establishedSessionKeepsReconnecting() {
        final AtomicReference<IBackoffStrategy> backoff = new AtomicReference<>();
        final Bot reconnecting =
                new Bot(
                        this.executor,
                        null,
                        (token, strategy) -> {
                            backoff.set(strategy);
                            return this.client;
                        },
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        reconnecting.start(this.token(), () -> this.sessionEvents.add("connection lost"), () -> {});
        final IBackoffStrategy strategy = backoff.get();
        for (int attempt = 0; attempt <= 2 * Bot.CONNECTION_RETRIES; attempt++) {
            assertTrue(strategy.get() >= 0, "attempt " + attempt);
        }
        this.runQueuedTasks();
        assertTrue(this.sessionEvents.isEmpty());
        reconnecting.close();
    }

    @Test
    void buildFailureAfterCloseStopsTheExecutor() {
        final AtomicReference<Bot> building = new AtomicReference<>();
        final Bot failing =
                new Bot(
                        this.executor,
                        null,
                        (token, backoff) -> {
                            building.get().close();
                            throw new IllegalStateException("offline");
                        },
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        building.set(failing);
        assertThrows(
                IllegalStateException.class, () -> failing.start(this.token(), () -> {}, () -> {}));
        assertTrue(this.executor.isShutdown());
    }

    @Test
    void buildFailureWithoutCloseLeavesClosingToTheSession() throws Exception {
        final Bot failing =
                new Bot(
                        this.executor,
                        null,
                        (token, backoff) -> {
                            throw new IllegalStateException("offline");
                        },
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        assertThrows(
                IllegalStateException.class, () -> failing.start(this.token(), () -> {}, () -> {}));
        assertFalse(this.executor.isShutdown());
        failing.close();
        assertTrue(this.executor.awaitTermination(2, TimeUnit.SECONDS));
    }

    @Test
    void connectionThreadsDoNotKeepTheGameRunning() throws Exception {
        final ScheduledThreadPoolExecutor botExecutor = Bot.newExecutor();
        try {
            assertTrue(botExecutor.submit(() -> Thread.currentThread().isDaemon()).get());
            assertTrue(botExecutor.getRemoveOnCancelPolicy());
        } finally {
            botExecutor.shutdownNow();
        }
    }

    @Test
    void closedBotDoesNotStartDeviceAuthorization() throws Exception {
        final ScheduledThreadPoolExecutor localExecutor = new ScheduledThreadPoolExecutor(1);
        final DeviceFlowController controller = mock(DeviceFlowController.class);
        final Bot controlled =
                new Bot(
                        localExecutor,
                        controller,
                        (token, backoff) -> this.client,
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        try {
            controlled.close();
            assertTrue(localExecutor.awaitTermination(2, TimeUnit.SECONDS));
            assertThrows(
                    IllegalStateException.class,
                    () -> controlled.authorize(token -> {}, this.errors::add));
            verify(controller, never())
                    .startOAuth2DeviceAuthorizationGrantType(any(), any(), any());
            verify(controller).close();
        } finally {
            controlled.close();
        }
    }

    @Test
    void deviceFlowResultIsPassedOn() {
        final DeviceFlowController controller = mock(DeviceFlowController.class);
        final DeviceAuthorization request = mock(DeviceAuthorization.class);
        when(request.getCompleteUri()).thenReturn("https://id.twitch.tv/activate?code=test");
        final AtomicReference<Consumer<DeviceTokenResponse>> response = new AtomicReference<>();
        when(controller.startOAuth2DeviceAuthorizationGrantType(any(), any(), any()))
                .thenAnswer(
                        invocation -> {
                            response.set(invocation.getArgument(2));
                            return request;
                        });
        final Bot controlled =
                new Bot(
                        this.executor,
                        controller,
                        (token, backoff) -> this.client,
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        final OAuth2Credential token = this.token();
        controlled.authorize(
                credential -> this.messages.add(credential.getUserName()), this.errors::add);
        final DeviceTokenResponse approved = mock(DeviceTokenResponse.class);
        when(approved.getCredential()).thenReturn(token);
        response.get().accept(approved);
        response.get().accept(mock(DeviceTokenResponse.class));
        assertEquals(List.of("streamer"), this.messages);
        assertEquals(
                List.of("Twitch authorization failed. Use /regenerateauthurl to try again."),
                this.errors);
        controlled.close();
    }

    @Test
    void closingStopsExecutorAndIgnoresLateMessages() throws Exception {
        this.start();
        this.bot.close();
        this.bot.close();
        assertTrue(this.executor.awaitTermination(2, TimeUnit.SECONDS));
        verify(this.client).close();
        this.bot.receiveMessage(List.of(), "viewer", "late");
        assertTrue(this.messages.isEmpty());
        assertFalse(this.bot.sendChatMessage("late"));
    }

    @Test
    void cancelledDeviceFlowAcceptsTheLibraryNullResponse() {
        final DeviceFlowController controller = mock(DeviceFlowController.class);
        final DeviceAuthorization request = mock(DeviceAuthorization.class);
        when(request.getCompleteUri()).thenReturn("https://id.twitch.tv/activate?code=test");
        final AtomicReference<Consumer<DeviceTokenResponse>> response = new AtomicReference<>();
        when(controller.startOAuth2DeviceAuthorizationGrantType(any(), any(), any()))
                .thenAnswer(
                        invocation -> {
                            response.set(invocation.getArgument(2));
                            return request;
                        });
        final Bot controlled =
                new Bot(
                        this.executor,
                        controller,
                        (token, backoff) -> this.client,
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        assertEquals(
                URI.create(request.getCompleteUri()),
                controlled.authorize(token -> this.messages.add("authorized"), this.errors::add));
        controlled.close();
        response.get().accept(null);
        assertTrue(this.messages.isEmpty());
        assertTrue(this.errors.isEmpty());
    }

    @Test
    void closeReleasesMonitorBeforeWaitingForTransportCallbacks() throws Exception {
        this.start();
        doAnswer(
                        invocation -> {
                            final FutureTask<Void> callback =
                                    new FutureTask<>(
                                            () -> {
                                                this.bot.receiveMessage(
                                                        List.of(), "viewer", "late");
                                                return null;
                                            });
                            Thread.ofPlatform().daemon(true).start(callback);
                            callback.get(2, TimeUnit.SECONDS);
                            return null;
                        })
                .when(this.client)
                .close();
        this.bot.close();
        assertTrue(this.executor.awaitTermination(2, TimeUnit.SECONDS));
        assertTrue(this.messages.isEmpty());
    }

    @Test
    void transportCloseFailureIsReportedAndStillStopsTheExecutor() throws Exception {
        this.start();
        doThrow(new IllegalStateException("close failed")).when(this.client).close();
        this.bot.close();
        assertTrue(this.executor.awaitTermination(2, TimeUnit.SECONDS));
        assertEquals(List.of(Bot.CLOSE_FAILED), this.errors);
    }

    @Test
    void closeDuringAReconnectReturnsAtOnce() throws Exception {
        final ScheduledThreadPoolExecutor botExecutor = Bot.newExecutor();
        final CountDownLatch drop = new CountDownLatch(1);
        final CountDownLatch reconnecting = new CountDownLatch(1);
        final ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread.ofPlatform().daemon(true).start(() -> acceptOnceThenDrop(server, drop));
        final Bot real =
                new Bot(
                        botExecutor,
                        null,
                        (token, backoff) -> {
                            final TwitchChat chat =
                                    TwitchChatBuilder.builder()
                                            .withBaseUrl("ws://127.0.0.1:" + server.getLocalPort())
                                            .withScheduledThreadPoolExecutor(botExecutor)
                                            .withConnectionBackoffStrategy(backoff)
                                            .build();
                            chat.getEventManager()
                                    .onEvent(
                                            ChatConnectionStateEvent.class,
                                            event -> {
                                                if (event.getState()
                                                        == WebsocketConnectionState.RECONNECTING) {
                                                    reconnecting.countDown();
                                                }
                                            });
                            return chat;
                        },
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        real.start(this.token(), () -> this.sessionEvents.add("connection lost"), () -> {});
        drop.countDown();
        assertTrue(reconnecting.await(30, TimeUnit.SECONDS));
        final long started = System.nanoTime();
        real.close();
        final long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        System.out.println(
                "Bot.close during a twitch4j reconnect returned after " + millis + " ms");
        assertTrue(millis < 200, "Bot.close took " + millis + " ms");
        assertTrue(botExecutor.awaitTermination(30, TimeUnit.SECONDS));
        assertTrue(this.sessionEvents.isEmpty());
        assertTrue(this.errors.isEmpty());
    }

    // Answers one WebSocket handshake (RFC 6455 section 4.2.2), refuses every later connection and
    // drops the open one on request, which starts twitch4j's reconnect loop.
    private static void acceptOnceThenDrop(final ServerSocket server, final CountDownLatch drop) {
        try (server;
                Socket socket = server.accept()) {
            server.close();
            final BufferedReader request =
                    new BufferedReader(
                            new InputStreamReader(
                                    socket.getInputStream(), StandardCharsets.ISO_8859_1));
            String key = null;
            for (String line = request.readLine();
                    line != null && !line.isEmpty();
                    line = request.readLine()) {
                if (line.regionMatches(true, 0, "Sec-WebSocket-Key:", 0, 18)) {
                    key = line.substring(18).trim();
                }
            }
            final byte[] digest =
                    MessageDigest.getInstance("SHA-1")
                            .digest(
                                    (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
                                            .getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream()
                    .write(
                            ("HTTP/1.1 101 Switching Protocols\r\n"
                                            + "Upgrade: websocket\r\n"
                                            + "Connection: Upgrade\r\n"
                                            + "Sec-WebSocket-Accept: "
                                            + Base64.getEncoder().encodeToString(digest)
                                            + "\r\n\r\n")
                                    .getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();
            drop.await();
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    void newSessionSendsWhileThePreviousOneIsStillClosing() throws Exception {
        this.start();
        final CountDownLatch closing = new CountDownLatch(1);
        doAnswer(
                        invocation -> {
                            awaitUninterruptibly(closing);
                            return null;
                        })
                .when(this.client)
                .close();
        assertTimeoutPreemptively(Duration.ofMillis(200), this.bot::close);
        final TwitchChat nextClient = mock(TwitchChat.class, RETURNS_DEEP_STUBS);
        final Map<Class<?>, Consumer<Object>> nextListeners = new HashMap<>();
        capture(nextClient, nextListeners);
        when(nextClient.getState()).thenReturn(WebsocketConnectionState.CONNECTED);
        when(nextClient.isChannelJoined("streamer")).thenReturn(true);
        when(nextClient.sendMessage(any(), any(), any(), any())).thenReturn(true);
        // One thread runs the start-up login check before the empty task below.
        final ScheduledThreadPoolExecutor nextExecutor = new ScheduledThreadPoolExecutor(1);
        final Bot next =
                new Bot(
                        nextExecutor,
                        null,
                        (token, backoff) -> nextClient,
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.sender() + ": " + message.text()),
                        this.errors::add);
        next.start(this.token(), () -> {}, () -> {});
        nextExecutor.submit(() -> {}).get(2, TimeUnit.SECONDS);
        assertTrue(next.sendChatMessage("hello"));
        assertFalse(this.bot.sendChatMessage("twice"));
        this.bot.receiveMessage(List.of(), "viewer", "shown twice");
        verify(this.client, never()).sendMessage(any(), any(), any(), any());
        assertTrue(this.messages.isEmpty());
        twitchAccepts(nextListeners);
        assertEquals(List.of("streamer: hello"), this.messages);
        closing.countDown();
        verify(this.client, timeout(2000)).close();
        assertTrue(this.executor.awaitTermination(2, TimeUnit.SECONDS));
        next.close();
        assertTrue(nextExecutor.awaitTermination(2, TimeUnit.SECONDS));
    }

    @Test
    void readsAccountNameAfterClientConstructionEnrichesCredential() {
        final OAuth2Credential token = mock(OAuth2Credential.class);
        final Bot controlled =
                new Bot(
                        this.executor,
                        null,
                        (credential, backoff) -> {
                            when(credential.getUserName()).thenReturn("streamer");
                            return this.client;
                        },
                        credential -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        controlled.start(token, () -> {}, () -> {});
        verify(this.client).joinChannel("streamer");
        controlled.close();
    }

    @Test
    void controllerCloseFailureIsReportedAndStillStopsTheExecutor() throws Exception {
        final DeviceFlowController controller = mock(DeviceFlowController.class);
        final Bot controlled =
                new Bot(
                        this.executor,
                        controller,
                        (token, backoff) -> this.client,
                        token -> Optional.of(true),
                        this::renew,
                        message -> this.messages.add(message.text()),
                        this.errors::add);
        doThrow(new IllegalStateException("controller close failed")).when(controller).close();
        controlled.close();
        assertTrue(this.executor.awaitTermination(2, TimeUnit.SECONDS));
        assertEquals(List.of(Bot.CLOSE_FAILED), this.errors);
    }

    private static void awaitUninterruptibly(final CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
