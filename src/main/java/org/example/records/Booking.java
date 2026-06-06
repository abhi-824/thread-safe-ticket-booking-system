package org.example.records;

import org.example.Seat;

import java.time.Instant;
import java.util.List;

public record Booking(String bookingId, String userId, List<Seat> seatList, Instant creationTime) {
}
