package io.github.brainage04.simpletwitchchat.twitch;

import com.github.philippheuer.credentialmanager.domain.OAuth2Credential;
import java.net.URI;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

final class ChatbotSession {
    static final String CONNECTION_FAILED =
            "Could not connect to Twitch chat. Use /regenerateauthurl to try again.";
    static final String LOGIN_EXPIRED =
            "Your Twitch login has expired and could not be renewed. Open the new link below to log in again.";

    private final Supplier<Bot> bots;
    private final Runnable prompt;
    private final Runnable authorized;
    private final Consumer<String> errors;
    private Bot bot;
    private URI activationUri;
    private boolean completed;
    private boolean closed;

    ChatbotSession(
            final Supplier<Bot> bots,
            final Runnable prompt,
            final Runnable authorized,
            final Consumer<String> errors) {
        this.bots = bots;
        this.prompt = prompt;
        this.authorized = authorized;
        this.errors = errors;
    }

    synchronized URI getActivationUri() {
        return this.activationUri;
    }

    void initialize() {
        this.replace(current -> current == null, null);
    }

    void regenerate() {
        this.replace(current -> true, null);
    }

    private void expire(final Bot requestBot) {
        this.replace(current -> current == requestBot, LOGIN_EXPIRED);
    }

    private void replace(final Predicate<Bot> replaces, final String notice) {
        final Bot previous;
        final Bot requestBot;
        synchronized (this) {
            if (this.closed || !replaces.test(this.bot)) {
                return;
            }
            previous = this.bot;
            requestBot = this.bots.get();
            this.bot = requestBot;
            this.activationUri = null;
            this.completed = false;
        }
        closeBot(previous);
        if (notice != null) {
            this.errors.accept(notice);
        }
        try {
            requestBot.executeAuthorization(() -> this.requestAuthorization(requestBot));
        } catch (RuntimeException exception) {
            this.fail(
                    requestBot,
                    "Could not start Twitch authorization. Use /regenerateauthurl to try again.");
        }
    }

    private void requestAuthorization(final Bot requestBot) {
        synchronized (this) {
            if (this.closed || this.bot != requestBot) {
                return;
            }
        }
        try {
            final URI uri =
                    requestBot.authorize(
                            token -> this.complete(requestBot, token),
                            message -> this.fail(requestBot, message));
            synchronized (this) {
                // A response can finish before the initial HTTP request returns.
                if (this.bot != requestBot || this.completed) {
                    return;
                }
                this.activationUri = uri;
            }
            this.prompt.run();
        } catch (RuntimeException exception) {
            this.fail(requestBot, "Could not contact Twitch. Use /regenerateauthurl to try again.");
        }
    }

    private void complete(final Bot requestBot, final OAuth2Credential token) {
        synchronized (this) {
            if (this.bot != requestBot || this.completed) {
                return;
            }
            this.completed = true;
            this.activationUri = null;
        }
        try {
            requestBot.start(
                    token,
                    () -> this.fail(requestBot, CONNECTION_FAILED),
                    () -> this.expire(requestBot));
            synchronized (this) {
                if (this.bot == requestBot) {
                    this.authorized.run();
                }
            }
        } catch (RuntimeException exception) {
            this.fail(requestBot, CONNECTION_FAILED);
        }
    }

    private void fail(final Bot requestBot, final String message) {
        synchronized (this) {
            if (this.bot != requestBot) {
                return;
            }
            this.bot = null;
            this.activationUri = null;
            this.completed = false;
        }
        closeBot(requestBot);
        this.errors.accept(message);
    }

    boolean sendChatMessage(final String message) {
        final Bot current;
        synchronized (this) {
            current = this.bot;
        }
        if (current == null) {
            this.errors.accept(
                    "Twitch chat is not authorized. Use /regenerateauthurl to try again.");
            return false;
        }
        return current.sendChatMessage(message);
    }

    void close() {
        final Bot previous;
        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            previous = this.bot;
            this.bot = null;
            this.activationUri = null;
            this.completed = false;
        }
        closeBot(previous);
    }

    private static void closeBot(final Bot previous) {
        if (previous != null) {
            previous.close();
        }
    }
}
