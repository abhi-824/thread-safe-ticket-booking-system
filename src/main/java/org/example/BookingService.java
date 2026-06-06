package org.example;

import org.example.records.*;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class BookingService {
    ConcurrentHashMap<String, Seat> seatMap;
    ConcurrentHashMap<String, HoldInfo> activeHolds;
    ConcurrentHashMap<String, Booking> bookings;
    private final Duration TTL;
    private final ScheduledExecutorService timeoutExecutor;
    public BookingService(int numSeats,Duration TTL){
        this.seatMap=new ConcurrentHashMap<>();
        this.activeHolds=new ConcurrentHashMap<>();
        this.bookings=new ConcurrentHashMap<>();

        for (int i = 1; i <= numSeats; i++) {
            String seatId = "A-" + i;
            seatMap.put(seatId, new Seat(seatId));
        }

        this.TTL=TTL;
        this.timeoutExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "hold-timeout");
            t.setDaemon(true);
            return t;
        });
    }

    HoldResult holdSeats(List<String>seats, String userId){
        if(seats.isEmpty()){
            return HoldResult.failure("Bsdk seat tera baap dega");
        }
        for(String seatId:seats){
            if(seatMap.get(seatId)==null){
                return HoldResult.failure("Masti dekho mc, seat id sahi de be");
            }
        }

        List<Seat> heldSeats = new ArrayList<>(List.of());
        for(String seatId:seats){
            Seat seat=seatMap.get(seatId);
            if(seat.hold(userId, TTL)){
                heldSeats.add(seat);
            }else{
                for(Seat s:heldSeats){
                    s.releaseHold(userId);
                }
                return HoldResult.failure("Sunday ko mast naha dho ke aa");
            }
        }
        Instant expiry=Instant.now().plus(TTL);
        String holdId=UUID.randomUUID().toString();
        HoldInfo holdInfo=new HoldInfo(holdId,userId,heldSeats,expiry);
        activeHolds.put(holdId,holdInfo);
        // TODO: Schedule timeout here
        scheduleTimeout(holdInfo);
        return HoldResult.success(holdId,userId,heldSeats,expiry );
    }

    BookingResult confirmBooking(String holdId, String userId){
        if(activeHolds.get(holdId)==null){
            return BookingResult.failure("Abhi abhi mara, chocolate khaake");
        }
        HoldInfo holdInfo=activeHolds.get(holdId);
        if(!Objects.equals(holdInfo.holderId(), userId)){
            return BookingResult.failure("Tune kya mix kra hai pandurang!");
        }

        List<Seat> confirmedSeats= new ArrayList<>(List.of());
        for(Seat seat:holdInfo.seats()){
            if(seat.confirmBooking(userId)){
                confirmedSeats.add(seat);
            }else{
                activeHolds.remove(holdId);
                return BookingResult.failure("Aapne aane mei thodi der krdi");
            }
        }

        String bookingId=UUID.randomUUID().toString();
        Booking booking=new Booking(bookingId,userId,confirmedSeats,Instant.now());
        bookings.put(bookingId,booking);

        activeHolds.remove(holdId);

        return BookingResult.success(bookingId,confirmedSeats,userId);
    }
    private void scheduleTimeout(HoldInfo holdinfo){
        Map<String, SeatSnapshot> snapshotMap=new HashMap<>();
        for(Seat s:holdinfo.seats()){
            snapshotMap.put(s.seatId,s.getSnaphot());
        }
        timeoutExecutor.schedule(()->{
            HoldInfo expired=activeHolds.remove(holdinfo.holdId());
            if(expired==null)return;

            for(Seat s:holdinfo.seats()){
                s.releaseIfExpired(snapshotMap.get(s.seatId));
            }
        }, holdinfo.holdCreationTime().toEpochMilli() - Instant.now().toEpochMilli(),TimeUnit.MILLISECONDS);
    }
    public boolean releaseHold(String holdId, String userId){
        HoldInfo holdInfo=activeHolds.remove(holdId);
        if (!userId.equals(holdInfo.holderId())) {
            activeHolds.put(holdId, holdInfo);
            return false;
        }

        for(Seat s:holdInfo.seats()){
            s.releaseHold(userId);
        }
        return true;
    }
    public List<String> getAvailableSeats() {
        return seatMap.values().stream()
                .filter(Seat::isAvailable)
                .map(Seat::getSeatId)
                .sorted()
                .collect(Collectors.toList());
    }

    public Seat getSeat(String seatId) {
        return seatMap.get(seatId);
    }

    public Booking getBooking(String bookingId) {
        return bookings.get(bookingId);
    }
    public void shutdown() {
        timeoutExecutor.shutdown();
        try {
            timeoutExecutor.awaitTermination(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
