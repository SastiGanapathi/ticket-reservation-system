package com.ticketing.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ticketing.entity.Booking;

import java.util.List;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    List<Booking> findByUserId(String userId);

    List<Booking> findBySeatId(Long seatId);
}