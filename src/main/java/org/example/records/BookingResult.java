package org.example.records;

import org.example.Seat;

import java.util.List;

public record BookingResult(boolean isSuccess, String bookingId, List<Seat> seatList, String userId, String errorMessage) {
    public static BookingResult failure(String errorMessage){
        return new BookingResult(false, null,List.of(),null,errorMessage);
    }
    public static BookingResult success(String bookingId, List<Seat> seatList, String userId){
        return new BookingResult(true,bookingId,seatList,userId,"");
    }
}
