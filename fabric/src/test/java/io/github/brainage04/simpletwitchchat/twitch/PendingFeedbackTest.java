package io.github.brainage04.simpletwitchchat.twitch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PendingFeedbackTest {
    private final PendingFeedback<List<String>> feedback = new PendingFeedback<>();
    private final List<String> chat = new ArrayList<>();

    @Test
    void feedbackWithoutAPlayerIsShownInOrderOnTheNextJoin() {
        this.feedback.send(null, player -> player.add("authorisation expired"));
        this.feedback.send(null, player -> player.add("could not contact Twitch"));
        assertTrue(this.chat.isEmpty());
        this.feedback.flush(this.chat);
        this.feedback.flush(this.chat);
        assertEquals(List.of("authorisation expired", "could not contact Twitch"), this.chat);
    }

    @Test
    void feedbackWithAPlayerIsShownAfterAnyThatWaited() {
        this.feedback.send(null, player -> player.add("waiting"));
        this.feedback.send(this.chat, player -> player.add("now"));
        assertEquals(List.of("waiting", "now"), this.chat);
    }
}
