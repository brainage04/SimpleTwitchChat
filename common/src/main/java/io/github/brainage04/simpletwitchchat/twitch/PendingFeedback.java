package io.github.brainage04.simpletwitchchat.twitch;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Feedback for the player that waits for the next world join when no player exists yet. */
final class PendingFeedback<P> {
    private final List<Consumer<P>> pending = new ArrayList<>();

    void send(final P player, final Consumer<P> message) {
        if (player == null) {
            this.pending.add(message);
            return;
        }
        this.flush(player);
        message.accept(player);
    }

    void flush(final P player) {
        final List<Consumer<P>> waiting = List.copyOf(this.pending);
        this.pending.clear();
        waiting.forEach(message -> message.accept(player));
    }
}
