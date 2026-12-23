package de.notjan.bot.modules.tempvoice;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

final class RenameLimiter {

    static final int MAX_RENAMES = 2;
    static final Duration WINDOW = Duration.ofMinutes(10);

    private final Map<Long, Deque<Instant>> renames = new HashMap<>();

    synchronized Optional<Instant> blockedUntil(long channelId, Instant now) {
        Deque<Instant> recent = renames.get(channelId);
        if (recent == null) {
            return Optional.empty();
        }
        while (!recent.isEmpty() && !recent.peekFirst().plus(WINDOW).isAfter(now)) {
            recent.removeFirst();
        }
        return recent.size() < MAX_RENAMES ? Optional.empty() : Optional.of(recent.peekFirst().plus(WINDOW));
    }

    synchronized void record(long channelId, Instant now) {
        renames.computeIfAbsent(channelId, key -> new ArrayDeque<>()).addLast(now);
    }

    synchronized void forget(long channelId) {
        renames.remove(channelId);
    }
}
