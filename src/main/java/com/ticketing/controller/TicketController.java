package com.ticketing.controller;

import com.ticketing.dto.APIResponse;
import com.ticketing.dto.ConfirmBookingRequest;
import com.ticketing.dto.HoldRequest;
import com.ticketing.entity.Booking;
import com.ticketing.entity.Seat;
import com.ticketing.service.TicketReservationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TicketController {

    private final TicketReservationService ticketReservationService;

    @GetMapping("/events/{eventId}/seats")
    public ResponseEntity<APIResponse<List<Seat>>> getSeats(@PathVariable Long eventId) {
        List<Seat> seats = ticketReservationService.getSeatsForEvent(eventId);
        return ResponseEntity.ok(APIResponse.ok("Seats fetched", seats));
    }

    @PostMapping("/seats/hold")
    public ResponseEntity<APIResponse<Seat>> holdSeat(@Valid @RequestBody HoldRequest request) {
        Seat seat = ticketReservationService.holdSeat(request.getSeatId(), request.getUserId());
        return ResponseEntity.ok(APIResponse.ok("Seat held for 10 minutes", seat));
    }

    @PostMapping("/seats/confirm")
    public ResponseEntity<APIResponse<Booking>> confirmBooking(@Valid @RequestBody ConfirmBookingRequest request) {
        Booking booking = ticketReservationService.confirmBooking(request.getSeatId(), request.getUserId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(APIResponse.ok("Booking confirmed", booking));
    }

    @PostMapping("/seats/{seatId}/cancel")
    public ResponseEntity<APIResponse<Void>> cancelHold(@PathVariable Long seatId,
                                                          @RequestParam String userId) {
        ticketReservationService.cancelHold(seatId, userId);
        return ResponseEntity.ok(APIResponse.ok("Hold cancelled", null));
    }

    // -------------------------------------------------------
    // Basic exception handling so clients get clean JSON errors
    // -------------------------------------------------------
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<APIResponse<Void>> handleConflict(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(APIResponse.fail(e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<APIResponse<Void>> handleNotFound(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(APIResponse.fail(e.getMessage()));
    }
}