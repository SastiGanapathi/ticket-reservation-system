package com.ticketing.config;

import com.ticketing.service.TicketReservationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

///**
// * Listens to Redis keyspace expiry events. When a "seat:hold:{seatId}" key
// * expires (TTL reached without a confirm/cancel), this reverts the seat back
// * to AVAILABLE in MySQL, so a crashed/slow client can't permanently strand
// * a seat in HELD state.
// */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisKeyExpirationListener implements MessageListener {

    private static final String HOLD_KEY_PREFIX = "seat:hold:";

    private final RedisMessageListenerContainer listenerContainer;
    private final TicketReservationService ticketReservationService;

    @PostConstruct
    public void subscribe() {
        // "__keyevent@*__:expired" fires for every DB index; using the
        // pattern topic avoids hardcoding the DB index (usually 0).
        listenerContainer.addMessageListener(this, new PatternTopic("__keyevent@*__:expired"));
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String expiredKey = message.toString();

        if (expiredKey == null || !expiredKey.startsWith(HOLD_KEY_PREFIX)) {
            return;
        }

        try {
            Long seatId = Long.parseLong(expiredKey.substring(HOLD_KEY_PREFIX.length()));
            log.info("Hold expired for seatId={}, reverting to AVAILABLE", seatId);
            ticketReservationService.releaseExpiredHold(seatId);
        } catch (NumberFormatException e) {
            log.warn("Could not parse seatId from expired key: {}", expiredKey);
        }
    }
}
