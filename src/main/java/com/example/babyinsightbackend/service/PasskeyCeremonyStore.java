package com.example.babyinsightbackend.service;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds the server-side state of an in-flight WebAuthn ceremony.
 *
 * <p>Choice of storage: a short-lived, single-use, in-memory map. The application is
 * stateless (JWT filter, no HTTP session), so a session-scoped challenge is not
 * available; and re-issuing the challenge inside the JWT we hand to the browser would
 * let a client choose its own challenge, which defeats the point of the ceremony.
 * A server-held nonce therefore has to exist somewhere, and for a single-instance
 * deployment the cheapest correct place is process memory:
 *
 * <ul>
 *   <li>entries expire {@value #TTL_MINUTES} minutes after creation and are removed on
 *       first use, so a replayed response cannot be finished twice;</li>
 *   <li>the username is stored with the challenge, so login/finish can never be
 *       redirected to a different user than the one login/begin asked about;</li>
 *   <li>the map is bounded, so unauthenticated login/begin calls cannot grow memory
 *       without limit.</li>
 * </ul>
 *
 * <p>Trade-off: entries do not survive a restart and are not shared between instances.
 * A multi-instance deployment must move this map to a shared short-lived store (Redis
 * with TTL, or a database table with an expiry column) — the interface here is already
 * narrow enough for that swap.
 */
@Component
public class PasskeyCeremonyStore {

    static final Duration TTL = Duration.ofMinutes(5);
    static final int TTL_MINUTES = 5;
    private static final int MAX_PENDING = 1000;

    private final Map<String, PendingCeremony> pending = new ConcurrentHashMap<>();

    /**
     * Stores a new ceremony and returns its identifier.
     *
     * @param type     what the ceremony is going to finish.
     * @param username the user the ceremony belongs to (may be null before a user is known).
     * @param options  the serialized options sent to the browser, kept for auditing.
     * @return the ceremony identifier.
     */
    public String create(CeremonyType type, String username, String options) {
        purgeExpired();
        if (pending.size() >= MAX_PENDING) {
            evictOldest();
        }
        String id = UUID.randomUUID().toString();
        pending.put(id, new PendingCeremony(type, username, options, Instant.now()));
        return id;
    }

    /**
     * Removes and returns a ceremony, enforcing the type, the expiry and single use.
     *
     * @param id   the ceremony identifier.
     * @param type the ceremony type the caller expects.
     * @return the ceremony, or empty when it is unknown, expired or of another type.
     */
    public Optional<PendingCeremony> consume(String id, CeremonyType type) {
        if (id == null) {
            return Optional.empty();
        }
        PendingCeremony ceremony = pending.remove(id);
        if (ceremony == null || ceremony.getType() != type) {
            return Optional.empty();
        }
        if (ceremony.getCreatedAt().plus(TTL).isBefore(Instant.now())) {
            return Optional.empty();
        }
        return Optional.of(ceremony);
    }

    private void purgeExpired() {
        Instant cutoff = Instant.now().minus(TTL);
        pending.entrySet().removeIf(entry -> entry.getValue().getCreatedAt().isBefore(cutoff));
    }

    private void evictOldest() {
        pending.entrySet().stream()
                .min(Comparator.comparing(entry -> entry.getValue().getCreatedAt()))
                .map(Map.Entry::getKey)
                .ifPresent(pending::remove);
    }

    /**
     * The kind of WebAuthn ceremony a pending entry belongs to.
     */
    public enum CeremonyType {
        REGISTRATION,
        ASSERTION
    }

    /**
     * A single pending ceremony.
     */
    public static final class PendingCeremony {

        private final CeremonyType type;
        private final String username;
        private final String options;
        private final Instant createdAt;

        PendingCeremony(CeremonyType type, String username, String options, Instant createdAt) {
            this.type = type;
            this.username = username;
            this.options = options;
            this.createdAt = createdAt;
        }

        public CeremonyType getType() {
            return type;
        }

        public String getUsername() {
            return username;
        }

        public String getOptions() {
            return options;
        }

        public Instant getCreatedAt() {
            return createdAt;
        }
    }
}
