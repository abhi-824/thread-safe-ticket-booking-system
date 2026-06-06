package org.example.records;

import org.example.Seat;

import java.time.Instant;
import java.util.List;

public record HoldResult(String holdId,boolean isSuccess, List<Seat> seatIds, String holderId, Instant expiry, String errorMessage ) {
    public static HoldResult success(String holdId,String holderId, List<Seat>seatIds, Instant expiry){
        return new HoldResult(holdId,true,seatIds,holderId, expiry,"");
    }
    public static HoldResult failure(String errorMessage){
        return new HoldResult(null, false,List.of(),null,null,errorMessage);
    }
}
