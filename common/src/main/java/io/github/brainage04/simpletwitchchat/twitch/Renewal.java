package io.github.brainage04.simpletwitchchat.twitch;

import com.github.philippheuer.credentialmanager.domain.OAuth2Credential;

/**
 * What Twitch answered a refresh-token request: a new login, a refusal of the token, or no answer
 * that decides either way.
 */
record Renewal(EnumOutcome outcome, OAuth2Credential credential) {
    enum EnumOutcome {
        RENEWED,
        /** Twitch refused the refresh token, or there is none left: only a new login helps. */
        REFUSED,
        /** Twitch could not be asked or did not say: the next hourly check tries again. */
        UNKNOWN
    }

    static final Renewal REFUSED = new Renewal(EnumOutcome.REFUSED, null);
    static final Renewal UNKNOWN = new Renewal(EnumOutcome.UNKNOWN, null);

    static Renewal renewed(final OAuth2Credential credential) {
        return new Renewal(EnumOutcome.RENEWED, credential);
    }
}
