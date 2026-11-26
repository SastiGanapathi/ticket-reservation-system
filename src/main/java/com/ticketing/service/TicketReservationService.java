package com.ticketing.service;

import com.ticketing.entity.Booking;
import com.ticketing.entity.Seat;
import com.ticketing.entity.SeatStatus;
import com.ticketing.repository.BookingRepository;
import com.ticketing.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class TicketReservationService {

    private static final String LOCK_KEY_PREFIX = "lock:seat:";
    private static final String HOLD_KEY_PREFIX = "seat:hold:";

    private final RedissonClient redissonClient;
    private final RedisTemplate<String, String> redisTemplate;
    private final SeatRepository seatRepository;
    private final BookingRepository bookingRepository;

    @Value("${ticketing.hold.ttl-minutes:10}")
    private long holdTtlMinutes;

    @Value("${ticketing.lock.wait-seconds:5}")
    private long lockWaitSeconds;

    @Value("${ticketing.lock.lease-seconds:10}")
    private long lockLeaseSeconds;

    // ---------------------------------------------------------------
    // HOLD a seat
    // ---------------------------------------------------------------
    public Seat holdSeat(Long seatId, String userId) {
        RLock lock = redissonClient.getLock(LOCK_KEY_PREFIX + seatId);
        boolean locked = false;
        try {
            locked = lock.tryLock(lockWaitSeconds, lockLeaseSeconds, TimeUnit.SECONDS);
            if (!locked) {
                throw new IllegalStateException("Seat " + seatId + " is busy, try again");
            }

            String holdKey = HOLD_KEY_PREFIX + seatId;
            Boolean alreadyHeld = redisTemplate.hasKey(holdKey);
            if (Boolean.TRUE.equals(alreadyHeld)) {
                throw new IllegalStateException("Seat " + seatId + " is already held by another user");
            }

            Seat seat = seatRepository.findById(seatId)
                    .orElseThrow(() -> new IllegalArgumentException("Seat not found: " + seatId));

            if (seat.getStatus() != SeatStatus.AVAILABLE) {
                throw new IllegalStateException("Seat " + seatId + " is not available");
            }

            seat.setStatus(SeatStatus.HELD);
            seatRepository.save(seat);

            redisTemplate.opsForValue().set(holdKey, userId, Duration.ofMinutes(holdTtlMinutes));

            log.info("Seat {} held by user {} for {} minutes", seatId, userId, holdTtlMinutes);
            return seat;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while acquiring lock for seat " + seatId, e);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    // ---------------------------------------------------------------
    // CONFIRM booking
    // ---------------------------------------------------------------
    @Transactional
    public Booking confirmBooking(Long seatId, String userId) {
        RLock lock = redissonClient.getLock(LOCK_KEY_PREFIX + seatId);
        boolean locked = false;
        try {
            locked = lock.tryLock(lockWaitSeconds, lockLeaseSeconds, TimeUnit.SECONDS);
            if (!locked) {
                throw new IllegalStateException("Seat " + seatId + " is busy, try again");
            }

            String holdKey = HOLD_KEY_PREFIX + seatId;
            String holderId = redisTemplate.opsForValue().get(holdKey);

            if (holderId == null) {
                throw new IllegalStateException("Hold for seat " + seatId + " has expired or does not exist");
            }
            if (!holderId.equals(userId)) {
                throw new IllegalStateException("Seat " + seatId + " is held by a different user");
            }

            // Row-level lock (SELECT ... FOR UPDATE) as a DB-side safety net,
            // plus @Version optimistic check on save().
            Seat seat = seatRepository.findByIdForUpdate(seatId)
                    .orElseThrow(() -> new IllegalArgumentException("Seat not found: " + seatId));

            if (seat.getStatus() != SeatStatus.HELD) {
                throw new IllegalStateException("Seat " + seatId + " is not in a HELD state");
            }

            seat.setStatus(SeatStatus.BOOKED);
            seatRepository.save(seat); // triggers optimistic @Version check

            Booking booking = Booking.builder()
                    .seat(seat)
                    .userId(userId)
                    .status(Booking.BookingStatus.CONFIRMED)
                    .bookingTime(LocalDateTime.now())
                    .build();
            booking = bookingRepository.save(booking);

            redisTemplate.delete(holdKey);

            log.info("Booking confirmed for seat {} by user {}", seatId, userId);
            return booking;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while acquiring lock for seat " + seatId, e);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    // ---------------------------------------------------------------
    // CANCEL a hold manually (user backs out before confirming)
    // ---------------------------------------------------------------
    @Transactional
    public void cancelHold(Long seatId, String userId) {
        RLock lock = redissonClient.getLock(LOCK_KEY_PREFIX + seatId);
        boolean locked = false;
        try {
            locked = lock.tryLock(lockWaitSeconds, lockLeaseSeconds, TimeUnit.SECONDS);
            if (!locked) {
                throw new IllegalStateException("Seat " + seatId + " is busy, try again");
            }

            String holdKey = HOLD_KEY_PREFIX + seatId;
            String holderId = redisTemplate.opsForValue().get(holdKey);

            if (holderId != null && !holderId.equals(userId)) {
                throw new IllegalStateException("Cannot cancel a hold owned by another user");
            }

            revertSeatToAvailable(seatId);
            redisTemplate.delete(holdKey);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while acquiring lock for seat " + seatId, e);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    // ---------------------------------------------------------------
    // Called by RedisKeyExpirationListener when a hold's TTL elapses
    // ---------------------------------------------------------------
    @Transactional
    public void releaseExpiredHold(Long seatId) {
        RLock lock = redissonClient.getLock(LOCK_KEY_PREFIX + seatId);
        boolean locked = false;
        try {
            locked = lock.tryLock(lockWaitSeconds, lockLeaseSeconds, TimeUnit.SECONDS);
            if (!locked) {
                log.warn("Could not acquire lock to release expired hold for seat {}", seatId);
                return;
            }
            revertSeatToAvailable(seatId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void revertSeatToAvailable(Long seatId) {
        seatRepository.findByIdForUpdate(seatId).ifPresent(seat -> {
            if (seat.getStatus() == SeatStatus.HELD) {
                seat.setStatus(SeatStatus.AVAILABLE);
                seatRepository.save(seat);
                log.info("Seat {} reverted to AVAILABLE", seatId);
            }
        });
    }

    // ---------------------------------------------------------------
    // Query helpers
    // ---------------------------------------------------------------
    public List<Seat> getSeatsForEvent(Long eventId) {
        return seatRepository.findByEventId(eventId);
    }
}