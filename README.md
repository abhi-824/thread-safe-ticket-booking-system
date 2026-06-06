# Thread-Safe Ticket Booking System

A concurrent ticket booking system built in Java that demonstrates real-world race condition handling, atomic state transitions, and the ABA problem — implemented from scratch without any external concurrency libraries beyond `java.util.concurrent`.

---

## Core Requirements

- Temporary seat holds with TTL expiration
- Atomic state transitions (no double booking)
- Group booking with all-or-nothing semantics
- Race condition handling at millisecond granularity

---

## The Concurrency Challenges

### Challenge 1: Double Booking Race

The most obvious race — two users simultaneously see a seat as `AVAILABLE` and both try to hold it.

```mermaid
sequenceDiagram
    participant U1 as User 1
    participant U2 as User 2
    participant S as Seat A-3

    U1->>S: read state → AVAILABLE
    U2->>S: read state → AVAILABLE
    U1->>S: write HELD (User1)
    U2->>S: write HELD (User2) ← overwrites!
    Note over S: Both think they won. Double booking.
```

**Solution:** `AtomicReference.compareAndSet()` — only one CAS wins, the other retries and sees `HELD`.

```mermaid
sequenceDiagram
    participant U1 as User 1
    participant U2 as User 2
    participant S as Seat (AtomicReference)

    U1->>S: CAS(AVAILABLE → HELD by User1) ✓ wins
    U2->>S: CAS(AVAILABLE → HELD by User2) ✗ fails
    U2->>S: retry: read state → HELD
    U2-->>U2: return false (seat unavailable)
```

---

### Challenge 2: Hold Expiration Race (The ABA Problem)

A user is completing payment at the exact moment their hold expires. Both the confirmation thread and the timeout thread race to modify the same seat.

```mermaid
sequenceDiagram
    participant U as User Thread
    participant S as Seat
    participant T as Timeout Executor

    U->>S: holdSeats("A-3") → snapshot₁ captured
    T-->>T: scheduleTimeout(snapshot₁, holdId)
    U->>S: confirmBooking() → CAS(snapshot₁ → BOOKED)
    T->>S: releaseIfExpired(snapshot₁) → CAS fails (snapshot₁ gone)
    Note over S: Seat stays BOOKED. Correct ✓
```

```mermaid
sequenceDiagram
    participant U as User Thread
    participant S as Seat
    participant T as Timeout Executor

    U->>S: holdSeats("A-3") → snapshot₁ captured
    T->>S: releaseIfExpired(snapshot₁) → CAS(snapshot₁ → AVAILABLE) ✓
    U->>S: confirmBooking() → CAS(snapshot₁ → BOOKED) ✗ fails
    U-->>U: return BookingResult.failure("Hold expired")
    Note over S: Seat back to AVAILABLE. User told to retry ✓
```

**The ABA Problem specifically:** Without immutable snapshots, a stale timeout can release a *different user's* valid hold:

```
User A holds seat  →  snapshot₁ = {HELD, userA, t₁}
User A's hold expires → AVAILABLE
User B holds same seat → snapshot₂ = {HELD, userB, t₂}
User A's OLD timeout fires → sees state=HELD, releases it  ← BUG
```

**Solution:** `releaseIfExpired(expectedSnapshot)` does a reference-equality CAS. `snapshot₁ ≠ snapshot₂` even though both have `state=HELD`, because they are different objects in memory with different `holderId` and `holdExpiry`.

---

### Challenge 3: Group Booking Atomicity

A family wants 4 adjacent seats. Partial success (holding 3 of 4) is worse than total failure — the 3 held seats become orphaned until TTL expires.

```mermaid
flowchart TD
    A[holdSeats S1,S2,S3,S4] --> B[CAS: S1 AVAILABLE→HELD]
    B -->|success| C[CAS: S2 AVAILABLE→HELD]
    C -->|success| D[CAS: S3 AVAILABLE→HELD]
    D -->|success| E[CAS: S4 AVAILABLE→HELD]
    E -->|success| F{All succeeded?}
    E -->|fail| G[Rollback: release S1,S2,S3]
    F -->|yes| H[Schedule timeouts\nStore HoldInfo\nReturn success]
    F -->|no| G
    G --> I[Return failure]
```

**Two-Phase Reservation:**
- **Phase 1:** CAS-hold each seat individually. Track successful holds.
- **Decision:** If any CAS fails → rollback all held seats using their captured snapshots.
- **Phase 2 (commit):** Schedule per-hold timeout with captured snapshots.
- **Phase 2 (rollback):** `releaseIfExpired(snapshot)` on each held seat — safe even if another thread raced in between.

**Why no deadlock?** No locks are held across seats. Each CAS is instantaneous. Contention is per-seat, not global.

---

## State Machine

```mermaid
stateDiagram-v2
    [*] --> AVAILABLE: initial state

    AVAILABLE --> HELD: tryHold(userId)\nCAS succeeds
    HELD --> AVAILABLE: timeout fires\nreleaseIfExpired(snapshot)\nor manual release
    HELD --> BOOKED: confirmBooking(userId)\nCAS succeeds
    BOOKED --> [*]: terminal state

    note right of HELD
        Captured snapshot prevents
        ABA problem on timeout
    end note

    note right of BOOKED
        Cannot transition back.
        Permanent record.
    end note
```

Every transition is a single `compareAndSet` on an `AtomicReference<SeatSnapshot>`. **No explicit locks. No synchronized blocks.**

---

## Architecture

```mermaid
classDiagram
    class SeatState {
        <<enumeration>>
        AVAILABLE
        HELD
        BOOKED
    }

    class SeatSnapshot {
        <<record>>
        +SeatState state
        +String holderId
        +Instant holdExpiry
        +available() SeatSnapshot
        +isExpired() boolean
    }

    class Seat {
        +String seatId
        -AtomicReference~SeatSnapshot~ snapshot
        +hold(userId, duration) boolean
        +confirmBooking(userId) boolean
        +releaseHold(userId) boolean
        +releaseIfExpired(expected) boolean
        +getSnapshot() SeatSnapshot
    }

    class HoldInfo {
        <<record>>
        +String holdId
        +String userId
        +List~Seat~ seats
        +Instant expiry
    }

    class BookingService {
        -ConcurrentHashMap~String,Seat~ seatMap
        -ConcurrentHashMap~String,HoldInfo~ activeHolds
        -ConcurrentHashMap~String,Booking~ bookings
        -ScheduledExecutorService timeoutExecutor
        +holdSeats(seatIds, userId) HoldResult
        +confirmBooking(holdId, userId) BookingResult
        +releaseHold(holdId, userId) boolean
        -scheduleTimeout(holdInfo) void
    }

    BookingService --> Seat
    BookingService --> HoldInfo
    Seat --> SeatSnapshot
    SeatSnapshot --> SeatState
```

---

## Key Design Decisions

### Immutable `SeatSnapshot` over mutable fields

If `SeatSnapshot` had mutable fields:
```java
// WRONG
entry.state = HELD;          // write 1
entry.holderId = userId;     // write 2  ← another thread reads here
entry.holdExpiry = expiry;   // write 3
```
CPU store buffers and reordering mean another thread can observe a partially-written object. Two separate `volatile` writes still have a window between them.

**Fix:** Bundle all state into one immutable object. Publish it atomically via `AtomicReference.set()`. By the time any reader can see the reference, all fields are already written and visible — Java Memory Model's *safe publication* guarantee.

```java
// CORRECT
SeatSnapshot next = new SeatSnapshot(HELD, userId, expiry); // all fields set in constructor
snapshot.compareAndSet(current, next);                       // single atomic publish
```

### Per-hold timeout scheduling over periodic sweeps

Unlike a cache where a periodic cleanup sweep makes sense, each hold schedules its own timeout at creation time:

```java
timeoutExecutor.schedule(
    () -> expireHold(holdId, snapshots),
    holdDuration.toMillis(),
    TimeUnit.MILLISECONDS
);
```

This fires at exactly the right time with the exact snapshot captured at hold creation — enabling precise ABA prevention without a global sweep.

### `activeHolds` as a separate index

`Seat` only knows its own state. `activeHolds` maps `holdId → [seatIds]` for O(1) lookup during confirmation and group rollback. Without it, confirming a group booking would require scanning all seats for `holderId == userId` — and would break when a user has two simultaneous holds.

---

## Synchronization Strategy Comparison

| | Pessimistic (locks) | Optimistic (CAS) | Two-Phase CAS |
|---|---|---|---|
| Double booking | ✓ | ✓ | ✓ |
| Hold expiry race | Needs extra version tracking | ✓ with snapshots | ✓ with snapshots |
| Group booking | Lock ordering (deadlock risk) | Complex rollback | Built-in rollback |
| ABA problem | Needs holderId check inside lock | ✓ reference equality | ✓ reference equality |
| Throughput | Lower — threads block | High — retry only | High — retry + rollback |
| Deadlock risk | Yes (without ordering) | None | None |

This implementation uses **Two-Phase CAS with immutable snapshots** — the production-recommended approach.

---

## Running

```bash
mvn compile
mvn exec:java -Dexec.mainClass="org.example.Main"
```

Expected output covers 8 scenarios: initial state, single booking, group booking, concurrent race (exactly 1 winner), hold expiration, failed confirmation after expiry, manual release, and final state.

---

## Concepts Demonstrated

- `AtomicReference.compareAndSet()` for lock-free state transitions
- Immutable value objects for safe publication (Java Memory Model)
- ABA problem and snapshot-based prevention
- Two-phase commit/rollback pattern for multi-resource atomicity
- `ScheduledExecutorService` with daemon threads for TTL management
- `ConcurrentHashMap` semantics — per-bucket atomicity, not cross-key atomicity
- Why `ConcurrentHashMap` protects the pointer but not the object it points to