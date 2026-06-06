package org.example.records;

import org.example.Seat;

import java.time.Instant;
import java.util.List;

public record HoldInfo(String holdId, String holderId, List<Seat> seats, Instant holdCreationTime) {
}
