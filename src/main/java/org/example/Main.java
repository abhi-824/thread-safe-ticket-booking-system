package org.example;

import org.example.records.BookingResult;
import org.example.records.HoldResult;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class Main {
    public static void main(String[] args) throws Exception {
        // Create a booking service with 10 seats and 5-second default hold duration
        BookingService service = new BookingService(10, Duration.ofSeconds(5));

        System.out.println("=== Ticket Booking System Demo ===\n");

        // 1. Basic Operations
        System.out.println("--- 1. Initial State ---");
        List<String> available = service.getAvailableSeats();
        System.out.println("Available seats: " + available);
        System.out.println("Total available: " + available.size());

        // 2. Single Seat Booking Flow
        System.out.println("\n--- 2. Single Seat Booking ---");
        HoldResult hold1 = service.holdSeats(List.of("A-1"), "User1");
        if (hold1.isSuccess()) {
            System.out.println("User1 held seat A-1, holdId: " + hold1.holdId());
            System.out.println("Hold expires at: " + hold1.expiry());

            BookingResult booking1 = service.confirmBooking(hold1.holdId(), "User1");
            if (booking1.isSuccess()) {
                System.out.println("User1 confirmed booking: " + booking1.bookingId());
                System.out.println("Booked seats: " + booking1.seatList());
            }
        }
        System.out.println("Available after booking A-1: " + service.getAvailableSeats().size());

        // 3. Group Booking (Two-Phase Reservation)
        System.out.println("\n--- 3. Group Booking ---");
        List<String> groupSeats = List.of("A-3", "A-4", "A-5");
        HoldResult hold2 = service.holdSeats(groupSeats, "User2");
        if (hold2.isSuccess()) {
            System.out.println("User2 held group: " + hold2.seatIds());

            BookingResult booking2 = service.confirmBooking(hold2.holdId(), "User2");
            if (booking2.isSuccess()) {
                System.out.println("User2 confirmed group booking: " + booking2.bookingId());
            }
        }
        System.out.println("Available after group booking: " + service.getAvailableSeats());

        // 4. Concurrent Booking Race
        System.out.println("\n--- 4. Concurrent Booking Race ---");
        System.out.println("5 threads racing to hold seat A-6...");

        int numThreads = 5;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(numThreads);
        AtomicInteger successCount = new AtomicInteger(0);
        List<String> winners = Collections.synchronizedList(new ArrayList<>());

        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        for (int i = 0; i < numThreads; i++) {
            final String userId = "Racer" + i;
            executor.submit(() -> {
                try {
                    startLatch.await(); // Wait for signal to start together
                    HoldResult result = service.holdSeats(List.of("A-6"), userId);
                    if (result.isSuccess()) {
                        successCount.incrementAndGet();
                        winners.add(userId);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown(); // Signal all threads to start
        doneLatch.await();      // Wait for all to complete
        executor.shutdown();

        System.out.println("Winners: " + winners + " (expected: 1 winner)");
        System.out.println("Success count: " + successCount.get());

        // 5. Hold Expiration Test
        System.out.println("\n--- 5. Hold Expiration ---");
        HoldResult hold3 = service.holdSeats(List.of("A-7"), "User3");
        if (hold3.isSuccess()) {
            System.out.println("User3 held A-7 with 1-second expiration");
            System.out.println("A-7 available before expiry: " + service.getSeat("A-7").isAvailable());

            Thread.sleep(15000); // Wait for hold to expire

            System.out.println("A-7 available after expiry: " + service.getSeat("A-7").isAvailable());
        }

        // 6. Failed Confirmation (Hold Expired)
        System.out.println("\n--- 6. Failed Confirmation ---");
        HoldResult hold4 = service.holdSeats(List.of("A-8"), "User4");
        if (hold4.isSuccess()) {
            System.out.println("User4 held A-8 with 1-second expiration");

            Thread.sleep(15000); // Let it expire

            BookingResult booking4 = service.confirmBooking(hold4.holdId(), "User4");
            System.out.println("Confirmation after expiry - success: " + booking4.isSuccess());
            System.out.println("Error: " + booking4.errorMessage());
            System.out.println("A-8 available (released): " + service.getSeat("A-8").isAvailable());
        }

        // 7. Release Hold Manually
        System.out.println("\n--- 7. Manual Release ---");
        HoldResult hold5 = service.holdSeats(List.of("A-9"), "User5");
        if (hold5.isSuccess()) {
            System.out.println("User5 held A-9");
            System.out.println("A-9 available before release: " + service.getSeat("A-9").isAvailable());

            boolean released = service.releaseHold(hold5.holdId(), "User5");
            System.out.println("Release successful: " + released);
            System.out.println("A-9 available after release: " + service.getSeat("A-9").isAvailable());
        }

        // 8. Cleanup
        System.out.println("\n--- 8. Final State ---");
        System.out.println("Remaining available seats: " + service.getAvailableSeats());
        service.shutdown();
        System.out.println("\nBooking service shut down.");
    }
}