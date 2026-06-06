package org.example.records;

import org.example.SeatState;

import java.time.Instant;

public record SeatSnapshot(SeatState state, String holderId, Instant holdExpiry) {
    public static SeatSnapshot available(){
        return new SeatSnapshot(SeatState.AVAILABLE, null,null);
    }
    public boolean isExpired(){
        return holdExpiry != null && Instant.now().isAfter(holdExpiry);
    }
}
