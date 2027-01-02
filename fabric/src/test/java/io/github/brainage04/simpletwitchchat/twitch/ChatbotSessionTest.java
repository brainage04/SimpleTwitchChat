package io.github.brainage04.simpletwitchchat.twitch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.philippheuer.credentialmanager.domain.OAuth2Credential;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChatbotSessionTest {
    private static final URI URI_ONE = URI.create("https://id.twitch.tv/activate?code=one");
    private final Bot first = mock(Bot.class);
    private final Bot second = mock(Bot.class);
    private final ArrayDeque<Bot> bots = new ArrayDeque<>(List.of(this.first, this.second));
    private final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private final ChatbotSession session =
            new ChatbotSession(
                    this.bots::remove,
                    () -> this.events.add("prompt"),
                    () -> this.events.add("authorized"),
                    this.events::add);
    private Consumer<OAuth2Credential> success;
    private Consumer<String> failure;
    private Runnable connectionLost;
    private Runnable loginExpired;

    @BeforeEach
    void scheduleRequests() {
        for (Bot bot : List.of(this.first, this.second)) {
            doAnswer(
                            invocation -> {
                                this.jobs.add(invocation.getArgument(0));
                                return null;
                            })
                    .when(bot)
                    .executeAuthorization(any());
            doAnswer(
                            invocation -> {
                                this.connectionLost = invocation.getArgument(1);
                                this.loginExpired = invocation.getArgument(2);
                                return null;
                            })
                    .when(bot)
                    .start(any(), any(), any());
        }
    }

    private void request() {
        when(this.first.authorize(any(), any()))
                .thenAnswer(
                        invocation -> {
                            this.success = invocation.getArgument(0);
                            this.failure = invocation.getArgument(1);
                            return URI_ONE;
                        });
        this.session.initialize();
        this.jobs.remove().run();
    }

    @Test
    void authorizationPublishesPromptThenConnectsAndClearsExpiredLink() {
        this.request();
        assertEquals(URI_ONE, this.session.getActivationUri());
        final OAuth2Credential token = mock(OAuth2Credential.class);
        this.success.accept(token);
        verify(this.first).start(eq(token), any(), any());
        assertNull(this.session.getActivationUri());
        assertEquals(List.of("prompt", "authorized"), this.events);
    }

    private void connect() {
        this.request();
        this.success.accept(mock(OAuth2Credential.class));
        this.events.clear();
    }

    @Test
    void sendingWhileConnectedGoesThroughTheBot() {
        this.connect();
        when(this.first.sendChatMessage("hello")).thenReturn(true);
        assertTrue(this.session.sendChatMessage("hello"));
        assertFalse(this.session.sendChatMessage("rejected"));
        assertTrue(this.events.isEmpty());
    }

    @Test
    void expiredLoginIsReportedOnceAndRequestsANewLink() {
        this.connect();
        this.loginExpired.run();
        verify(this.first).close();
        assertEquals(List.of(ChatbotSession.LOGIN_EXPIRED), this.events);
        assertEquals(1, this.jobs.size());
        this.loginExpired.run();
        assertEquals(1, this.jobs.size());
        assertEquals(List.of(ChatbotSession.LOGIN_EXPIRED), this.events);
        when(this.second.authorize(any(), any())).thenReturn(URI_ONE);
        this.jobs.remove().run();
        assertEquals(URI_ONE, this.session.getActivationUri());
        assertEquals(List.of(ChatbotSession.LOGIN_EXPIRED, "prompt"), this.events);
    }

    @Test
    void lostConnectionIsReportedAndClosesTheBot() {
        this.connect();
        this.connectionLost.run();
        this.connectionLost.run();
        verify(this.first).close();
        assertEquals(List.of(ChatbotSession.CONNECTION_FAILED), this.events);
        assertFalse(this.session.sendChatMessage("hello"));
        verify(this.first, never()).sendChatMessage(any());
    }

    @Test
    void connectionThatGivesUpWhileStartingIsNotReportedAsAuthorized() {
        this.request();
        doAnswer(
                        invocation -> {
                            final Runnable lost = invocation.getArgument(1);
                            lost.run();
                            return null;
                        })
                .when(this.first)
                .start(any(), any(), any());
        this.success.accept(mock(OAuth2Credential.class));
        verify(this.first).close();
        assertEquals(List.of("prompt", ChatbotSession.CONNECTION_FAILED), this.events);
    }

    @Test
    void regenerationClosesOldRequestAndIgnoresItsLateResponse() {
        this.request();
        this.session.regenerate();
        verify(this.first).close();
        this.success.accept(mock(OAuth2Credential.class));
        this.failure.accept("old failure");
        verify(this.first, never()).start(any(), any(), any());
        verify(this.second, never()).close();
        assertNull(this.session.getActivationUri());
        assertEquals(List.of("prompt"), this.events);
    }

    @Test
    void shutdownBeforeRequestRunsDoesNotContactTwitch() {
        this.session.initialize();
        this.session.close();
        this.jobs.remove().run();
        verify(this.first).close();
        verify(this.first, never()).authorize(any(), any());
        assertNull(this.session.getActivationUri());
    }

    @Test
    void shutdownIsTerminal() {
        this.session.close();
        this.session.initialize();
        this.session.regenerate();
        assertNull(this.session.getActivationUri());
        assertTrue(this.jobs.isEmpty());
        verify(this.first, never()).executeAuthorization(any());
        verify(this.second, never()).executeAuthorization(any());
    }

    @Test
    void shutdownIgnoresLateAuthorizationAndIsIdempotent() {
        this.request();
        this.session.close();
        this.session.close();
        this.success.accept(mock(OAuth2Credential.class));
        verify(this.first).close();
        verify(this.first, never()).start(any(), any(), any());
        assertEquals(List.of("prompt"), this.events);
    }

    @Test
    void oauthFailureClearsLinkClosesResourcesAndAllowsRetry() {
        this.request();
        this.failure.accept("denied");
        verify(this.first).close();
        assertNull(this.session.getActivationUri());
        assertEquals(List.of("prompt", "denied"), this.events);
        this.session.regenerate();
        assertEquals(1, this.jobs.size());
    }

    @Test
    void requestConnectionFailureDoesNotEscapeOrLeaveAnActiveBot() {
        when(this.first.authorize(any(), any())).thenThrow(new IllegalStateException("offline"));
        this.session.initialize();
        this.jobs.remove().run();
        verify(this.first).close();
        assertFalse(this.session.sendChatMessage("hello"));
        assertTrue(this.events.getFirst().contains("Could not contact Twitch"));
    }

    @Test
    void chatConnectionFailureIsReportedInsteadOfAuthorizationSuccess() {
        this.request();
        doThrow(new IllegalStateException("offline")).when(this.first).start(any(), any(), any());
        this.success.accept(mock(OAuth2Credential.class));
        verify(this.first).close();
        assertFalse(this.events.contains("authorized"));
        assertTrue(this.events.getLast().contains("Could not connect to Twitch chat"));
    }

    @Test
    void completionBeforeRequestReturnsDoesNotPublishAnExpiredLink() {
        final OAuth2Credential token = mock(OAuth2Credential.class);
        when(this.first.authorize(any(), any()))
                .thenAnswer(
                        invocation -> {
                            final Consumer<OAuth2Credential> callback = invocation.getArgument(0);
                            callback.accept(token);
                            callback.accept(token);
                            return URI_ONE;
                        });
        this.session.initialize();
        this.session.initialize();
        assertEquals(1, this.jobs.size());
        this.jobs.remove().run();
        verify(this.first).start(eq(token), any(), any());
        assertNull(this.session.getActivationUri());
        assertEquals(List.of("authorized"), this.events);
    }

    @Test
    void shutdownDoesNotHoldSessionMonitorWhileTransportCloses() {
        this.request();
        doAnswer(
                        invocation -> {
                            final FutureTask<Void> callback =
                                    new FutureTask<>(
                                            () -> {
                                                this.success.accept(mock(OAuth2Credential.class));
                                                return null;
                                            });
                            Thread.ofPlatform().daemon(true).start(callback);
                            callback.get(2, TimeUnit.SECONDS);
                            return null;
                        })
                .when(this.first)
                .close();
        this.session.close();
        verify(this.first, never()).start(any(), any(), any());
        assertEquals(List.of("prompt"), this.events);
    }

    @Test
    void sendingBeforeAuthorizationReportsTheMissingLogin() {
        assertFalse(this.session.sendChatMessage("hello"));
        assertEquals(
                List.of("Twitch chat is not authorized. Use /regenerateauthurl to try again."),
                this.events);
    }

    @Test
    void authorizationThatCannotStartIsReportedClosedAndRetryable() {
        doThrow(new IllegalStateException("executor stopped"))
                .when(this.first)
                .executeAuthorization(any());
        this.session.initialize();
        verify(this.first).close();
        assertEquals(
                List.of(
                        "Could not start Twitch authorization. Use /regenerateauthurl to try again."),
                this.events);
        this.session.initialize();
        assertEquals(1, this.jobs.size());
    }
}
