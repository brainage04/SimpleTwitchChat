package io.github.brainage04.simpletwitchchat.twitch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.philippheuer.credentialmanager.domain.OAuth2Credential;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TwitchLoginTest {
    private static final String RENEWED =
            "{\"access_token\":\"new-access\",\"refresh_token\":\"new-refresh\","
                    + "\"expires_in\":5011271,\"scope\":[\"chat:read\"],\"token_type\":\"bearer\"}";
    private final AtomicInteger status = new AtomicInteger();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final AtomicInteger tokenStatus = new AtomicInteger(200);
    private final AtomicReference<String> tokenAnswer = new AtomicReference<>(RENEWED);
    private final List<String> tokenQueries = new CopyOnWriteArrayList<>();
    private final List<String> tokenBodies = new CopyOnWriteArrayList<>();
    private final OAuth2Credential credential = new OAuth2Credential("twitch", "token");
    private final OAuth2Credential refreshable =
            new OAuth2Credential(
                    "twitch", "expired", "refresh-one", null, "streamer", 3600, List.of());
    private HttpServer server;
    private TwitchLogin login;

    @BeforeEach
    void serveValidation() throws Exception {
        this.server =
                HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        this.server.createContext(
                "/oauth2/validate",
                exchange -> {
                    this.authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
                    exchange.sendResponseHeaders(this.status.get(), -1);
                    exchange.close();
                });
        this.server.createContext(
                "/oauth2/token",
                exchange -> {
                    this.tokenQueries.add(exchange.getRequestURI().getQuery());
                    this.tokenBodies.add(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    final byte[] answer = this.tokenAnswer.get().getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(this.tokenStatus.get(), answer.length);
                    exchange.getResponseBody().write(answer);
                    exchange.close();
                });
        this.server.start();
        this.login =
                new TwitchLogin(
                        "client",
                        "http://127.0.0.1:" + this.server.getAddress().getPort() + "/oauth2");
    }

    @AfterEach
    void stopServer() {
        this.server.stop(0);
    }

    @Test
    void acceptedTokenIsValid() {
        this.status.set(200);
        assertEquals(Optional.of(true), this.login.isCredentialValid(this.credential));
        assertEquals(List.of("OAuth token"), this.authorizations);
    }

    @Test
    void rejectedTokenHasExpired() {
        this.status.set(401);
        assertEquals(Optional.of(false), this.login.isCredentialValid(this.credential));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 403, 429, 500, 503})
    void otherAnswersMeanTheLoginCouldNotBeChecked(final int answer) {
        this.status.set(answer);
        assertEquals(Optional.empty(), this.login.isCredentialValid(this.credential));
    }

    @Test
    void unreachableTwitchMeansTheLoginCouldNotBeChecked() throws Exception {
        final int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            closedPort = socket.getLocalPort();
        }
        final TwitchLogin unreachable =
                new TwitchLogin("client", "http://127.0.0.1:" + closedPort + "/oauth2");
        assertEquals(Optional.empty(), unreachable.isCredentialValid(this.credential));
    }

    @Test
    void renewalReturnsTheNewAccessAndRefreshTokens() {
        final Renewal renewal = this.login.renew(this.refreshable);
        assertEquals(Renewal.EnumOutcome.RENEWED, renewal.outcome());
        assertEquals("new-access", renewal.credential().getAccessToken());
        assertEquals("new-refresh", renewal.credential().getRefreshToken());
        assertEquals(Integer.valueOf(5011271), renewal.credential().getExpiresIn());
    }

    @Test
    void renewalPostsThePublicClientRequestInTheBody() {
        this.login.renew(this.refreshable);
        final String body = this.tokenBodies.getFirst();
        assertTrue(body.contains("grant_type=refresh_token"), body);
        assertTrue(body.contains("refresh_token=refresh-one"), body);
        assertTrue(body.contains("client_id=client"), body);
        assertFalse(
                body.contains("client_secret"), "a public client sends no client secret: " + body);
        assertNull(this.tokenQueries.getFirst(), "the refresh token must not travel in the URL");
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401})
    void refusedRefreshTokenNeedsANewLogin(final int answer) {
        this.tokenStatus.set(answer);
        this.tokenAnswer.set("{\"status\":400,\"message\":\"Invalid refresh token\"}");
        assertEquals(Renewal.EnumOutcome.REFUSED, this.login.renew(this.refreshable).outcome());
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 429, 500, 503})
    void refreshAnswerThatSaysNothingAboutTheTokenIsUnknown(final int answer) {
        this.tokenStatus.set(answer);
        this.tokenAnswer.set("{\"status\":429,\"message\":\"Too Many Requests\"}");
        assertEquals(Renewal.EnumOutcome.UNKNOWN, this.login.renew(this.refreshable).outcome());
    }

    @Test
    void answerWithoutAnAccessTokenIsUnknown() {
        this.tokenAnswer.set("{\"status\":500,\"message\":\"Internal Server Error\"}");
        assertEquals(Renewal.EnumOutcome.UNKNOWN, this.login.renew(this.refreshable).outcome());
        this.tokenAnswer.set("{\"refresh_token\":\"new-refresh\"}");
        assertEquals(Renewal.EnumOutcome.UNKNOWN, this.login.renew(this.refreshable).outcome());
    }

    @Test
    void unreachableTokenEndpointIsUnknown() throws Exception {
        final int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            closedPort = socket.getLocalPort();
        }
        final TwitchLogin unreachable =
                new TwitchLogin("client", "http://127.0.0.1:" + closedPort + "/oauth2");
        assertEquals(Renewal.EnumOutcome.UNKNOWN, unreachable.renew(this.refreshable).outcome());
    }

    @Test
    void loginWithoutARefreshTokenCannotBeRenewed() {
        assertEquals(Renewal.EnumOutcome.REFUSED, this.login.renew(this.credential).outcome());
        assertTrue(this.tokenBodies.isEmpty());
    }

    @Test
    void renewalWritesNoFile(@TempDir final Path home) throws Exception {
        final String previousHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            assertEquals(Renewal.EnumOutcome.RENEWED, this.login.renew(this.refreshable).outcome());
            this.tokenStatus.set(401);
            assertEquals(Renewal.EnumOutcome.REFUSED, this.login.renew(this.refreshable).outcome());
        } finally {
            System.setProperty("user.home", previousHome);
        }
        try (Stream<Path> written = Files.list(home)) {
            assertEquals(List.of(), written.toList(), "tokens must stay in memory");
        }
    }
}
