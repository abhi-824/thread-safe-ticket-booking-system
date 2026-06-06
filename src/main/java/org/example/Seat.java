package org.example;

import org.example.records.HoldResult;
import org.example.records.SeatSnapshot;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public class Seat {
    private final AtomicReference<SeatSnapshot> snapshot;
    String seatId;

    public Seat(String seatId){
        this.seatId=seatId;
        this.snapshot=new AtomicReference<>(SeatSnapshot.available());
    }
    public SeatSnapshot getSnaphot(){
        return snapshot.get();
    }
    public String getSeatId(){
        return this.seatId;
    }

    public boolean isAvailable(){
        return snapshot.get().state()==SeatState.AVAILABLE;
    }
    public boolean hold(String userId, Duration holdDuration){
        while(true){
            SeatSnapshot current=snapshot.get();
            if(current.state()==SeatState.BOOKED){
                return false;
            }
            if(current.state()==SeatState.HOLD&& !Objects.equals(current.holderId(), userId)){
                return false;
            }
            SeatSnapshot newSnapshot=new SeatSnapshot(SeatState.HOLD,userId, Instant.now().plus(holdDuration));

            if(snapshot.compareAndSet(current,newSnapshot)){
                return true;
            }
        }
    }
    public boolean releaseHold(String userId){
        while(true){
            SeatSnapshot newSnapshot=SeatSnapshot.available();
            SeatSnapshot current=snapshot.get();
            if(current.state()!=SeatState.HOLD){
                return false;
            }
            if(!Objects.equals(current.holderId(), userId))return false;
            if(snapshot.compareAndSet(current,newSnapshot)){
                return true;
            }
        }
    }
    public boolean confirmBooking(String userId){
        while(true){
            SeatSnapshot newSnapshot=new SeatSnapshot(SeatState.BOOKED,userId, null);
            SeatSnapshot current=snapshot.get();

            if(current.state()!=SeatState.HOLD){
                return false;
            }
            if(!Objects.equals(current.holderId(), userId))return false;
            if(current.isExpired()) {
                snapshot.compareAndSet(current,SeatSnapshot.available());
                return false;
            }

            if(snapshot.compareAndSet(current,newSnapshot)){
                return true;
            }
        }
    }
    public boolean releaseIfExpired(SeatSnapshot expectedSnap){
        return snapshot.compareAndSet(expectedSnap, SeatSnapshot.available());
    }

}
