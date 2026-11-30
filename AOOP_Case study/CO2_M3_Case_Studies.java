// CO-2: M3 Case Studies
// Consolidated Java code listings extracted from the supplied case-study PDF.
// Individual examples may define separate public classes and may require imports.

// ===== Case Study 1 - Smart Parking: shared types, allocator implementations, contract tests and saboteur =====
are shared by the three implementations.
public enum VehicleType { MOTORCYCLE, CAR, EV, ACCESSIBLE }
public record Vehicle(String id, VehicleType type) {
public Vehicle {
// value object: invalid vehicles cannot exist
if (id == null || id.isBlank()) throw new IllegalArgumentException("id must be non-blank");
if (type == null) throw new IllegalArgumentException("type must be non-null");
}
}
public record Allocation(String allocationId, String vehicleId, int spotNumber, VehicleType spotType) { }
public class NoSpotAvailableException extends Exception {
public NoSpotAvailableException(VehicleType t) { super("No free " + t + " spot"); }
}

Q1. Preconditions, postconditions and class invariants of SpotAllocator
The operations under contract are allocate(Vehicle), release(String allocationId),
availableSpots(VehicleType) and findAllocation(String vehicleId).
Kind

Operation

Clause

Precondition

allocate

P1: vehicle != null. P2: vehicle id is non-blank and its type is non-null (guaranteed by
the Vehicle record). P3: the vehicle is not already allocated
(findAllocation(id).isEmpty()).

Precondition

release

P4: allocationId refers to an allocation that is currently active (not null, not unknown, not
already released).

Precondition

availableSpots /
findAllocation

P5: argument is non-null.

Postcondition

allocate (success)

Q1: result is non-null. Q2: result.spotType() == vehicle.type() (restriction
respected). Q3: 1 <= spotNumber <= capacity(type). Q4: spot was free before and is
occupied after. Q5: availableSpots(type) decreased by exactly 1, all other types
unchanged. Q6: findAllocation(vehicle.id()) now returns the result.

Postcondition

allocate (failure)

Q7: if no spot of the type is free, NoSpotAvailableException is thrown and no state
changes.

Postcondition

release

Q8: spot is free again, availableSpots(type) increased by 1,
findAllocation(vehicleId) is empty, spot can be re-allocated.

Postcondition

queries

Q9: availableSpots returns a value in [0, capacity]; queries never change state.

Class invariant

all (before and after
every public call)

I1: no two active allocations share the same (spotType, spotNumber). I2: a vehicle has at
most one active allocation. I3: for each type, occupied + available == capacity. I4:
allocationId values are unique and never reused while active. I5: capacities are fixed
after construction.

Six additional contract clauses that are not part of the method signature
#

Clause

Statement

C1

Exception contract

Only IllegalArgumentException (null/unknown argument), IllegalStateException
(vehicle already parked) and the checked NoSpotAvailableException (lot full) may be thrown.
NullPointerException, IndexOutOfBoundsException etc. are contract violations.

C2

Failure atomicity

If any method throws, the observable state (availability counts, allocations) is identical to the state
before the call.

C3

Thread safety

All methods may be called concurrently; two concurrent allocate calls never receive the same
spot (invariant I1 holds under concurrency).

C4

No argument mutation / no
retention

The allocator never mutates the Vehicle argument and returned Allocation objects are
immutable.

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 2


#

Clause

Statement

C5

Allocation policy
(determinism)

The lowest-numbered free spot of the matching type is always chosen, so behaviour is
reproducible and testable.

C6

Performance bound

allocate, release and findAllocation must run in at most O(n) (n = spots of one type); the
optimised implementations promise O(log n) / O(1). Queries must not block on I/O - the allocator
performs no I/O.

Q2. SpotAllocator interface contract written as Javadoc (before any implementation)
/**
* Allocates parking spots to vehicles.
*
* <h3>Class invariants (hold before and after every public call)</h3>
* <ul>
*
<li>I1: no two active allocations share the same (spotType, spotNumber).</li>
*
<li>I2: a vehicle has at most one active allocation.</li>
*
<li>I3: for every type, occupied + available == capacity.</li>
*
<li>I4: allocation ids are unique among active allocations.</li>
* </ul>
* <h3>General clauses</h3>
* <ul>
*
<li>C1 Exceptions: only IllegalArgumentException, IllegalStateException, NoSpotAvailableException.</li>
*
<li>C2 Failure atomicity: a call that throws leaves the state unchanged.</li>
*
<li>C3 Thread safety: every method is safe for concurrent use.</li>
*
<li>C4 Arguments are never mutated; returned objects are immutable.</li>
*
<li>C5 Policy: the lowest-numbered free spot of the vehicle's type is chosen.</li>
*
<li>C6 Complexity: at most O(n) per call; no I/O.</li>
* </ul>
*/
public interface SpotAllocator {
/**
* Allocates a spot to the given vehicle.
*
* @pre vehicle != null
* @pre the vehicle has no active allocation
* @post result != null and result.spotType() == vehicle.type()
* @post 1 <= result.spotNumber() <= capacity(vehicle.type()); it is the lowest free number (C5)
* @post availableSpots(vehicle.type()) decreased by exactly 1
* @post findAllocation(vehicle.id()) contains the result
* @throws IllegalArgumentException if vehicle is null
(caller fault)
* @throws IllegalStateException
if the vehicle is already allocated
(caller fault)
* @throws NoSpotAvailableException if no free spot of that type; state unchanged (C2)
*/
Allocation allocate(Vehicle vehicle) throws NoSpotAvailableException;
/**
* Releases a previously issued allocation.
*
* @pre allocationId identifies an active allocation
* @post the spot is free, availableSpots(type) increased by 1, findAllocation(vehicleId) is empty
* @throws IllegalArgumentException if the id is null, unknown or already released (caller fault)
*/
void release(String allocationId);
/**
* @pre type != null
* @post 0 <= result <= capacity(type); pure query, no state change
*/
int availableSpots(VehicleType type);
/**
* @pre vehicleId != null
* @post returns the active allocation of the vehicle, or empty; pure query
*/
Optional<Allocation> findAllocation(String vehicleId);
}

Q3. Three implementations and how each satisfies the contract
All three satisfy the same contract but use different data structures and concurrency strategies - exactly what Liskov
substitutability allows.

Implementation A - ArrayScanAllocator (boolean[] scan, coarse lock)
public final class ArrayScanAllocator implements SpotAllocator {
private final EnumMap<VehicleType, boolean[]> taken = new EnumMap<>(VehicleType.class);
private final Map<String, Allocation> byVehicle = new HashMap<>();
private final Map<String, Allocation> byId = new HashMap<>();

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 3


private long seq = 0;
public ArrayScanAllocator(Map<VehicleType, Integer> capacity) {
for (VehicleType t : VehicleType.values()) taken.put(t, new boolean[capacity.getOrDefault(t, 0)]);
}
@Override public synchronized Allocation allocate(Vehicle v) throws NoSpotAvailableException {
if (v == null) throw new IllegalArgumentException("vehicle is null");
if (byVehicle.containsKey(v.id())) throw new IllegalStateException("already parked: " + v.id());
boolean[] spots = taken.get(v.type());
for (int i = 0; i < spots.length; i++) {
// lowest free spot first (C5)
if (!spots[i]) {
spots[i] = true;
Allocation a = new Allocation("A-" + (++seq), v.id(), i + 1, v.type());
byVehicle.put(v.id(), a);
byId.put(a.allocationId(), a);
return a;
}
}
throw new NoSpotAvailableException(v.type());
// nothing was modified (C2)
}
@Override public synchronized void release(String id) {
Allocation a = id == null ? null : byId.remove(id);
if (a == null) throw new IllegalArgumentException("unknown allocation: " + id);
byVehicle.remove(a.vehicleId());
taken.get(a.spotType())[a.spotNumber() - 1] = false;
}
@Override public synchronized int availableSpots(VehicleType t) {
int n = 0; for (boolean b : taken.get(t)) if (!b) n++; return n;
}
@Override public synchronized Optional<Allocation> findAllocation(String vehicleId) {
return Optional.ofNullable(byVehicle.get(vehicleId));
}
}

Why it satisfies the contract: the scan from index 0 gives C5 and Q2-Q4; the duplicate check gives P3;
synchronized on every method gives C3 and invariant I1/I3 under concurrency; the full-lot exception is thrown before
any write (C2). Complexity O(n).

Implementation B - PoolSpotAllocator (TreeSet of free spots, O(log n))
public final class PoolSpotAllocator implements SpotAllocator {
private final EnumMap<VehicleType, TreeSet<Integer>> free = new EnumMap<>(VehicleType.class);
private final EnumMap<VehicleType, Integer> capacity = new EnumMap<>(VehicleType.class);
private final Map<String, Allocation> byVehicle = new HashMap<>(), byId = new HashMap<>();
private long seq = 0;
public PoolSpotAllocator(Map<VehicleType, Integer> cap) {
for (VehicleType t : VehicleType.values()) {
int n = cap.getOrDefault(t, 0);
capacity.put(t, n);
TreeSet<Integer> s = new TreeSet<>();
for (int i = 1; i <= n; i++) s.add(i);
free.put(t, s);
}
}
@Override public synchronized Allocation allocate(Vehicle v) throws NoSpotAvailableException {
if (v == null) throw new IllegalArgumentException("vehicle is null");
if (byVehicle.containsKey(v.id())) throw new IllegalStateException("already parked: " + v.id());
Integer spot = free.get(v.type()).pollFirst();
// lowest number, O(log n)
if (spot == null) throw new NoSpotAvailableException(v.type());
// pollFirst changed nothing
Allocation a = new Allocation("B-" + (++seq), v.id(), spot, v.type());
byVehicle.put(v.id(), a); byId.put(a.allocationId(), a);
return a;
}
@Override public synchronized void release(String id) {
Allocation a = id == null ? null : byId.remove(id);
if (a == null) throw new IllegalArgumentException("unknown allocation: " + id);
byVehicle.remove(a.vehicleId());
free.get(a.spotType()).add(a.spotNumber());
}
@Override public synchronized int availableSpots(VehicleType t) { return free.get(t).size(); }
@Override public synchronized Optional<Allocation> findAllocation(String vid) {
return Optional.ofNullable(byVehicle.get(vid));
}
}

Why it satisfies the contract: the free-set contains exactly the unoccupied numbers, so I1 and I3 (free.size() +
occupied == capacity) hold by construction; pollFirst() realises C5 and meets the O(log n) promise of C6.

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 4


Implementation C - StripedLockAllocator (one ReentrantLock per vehicle type)
public final class StripedLockAllocator implements SpotAllocator {
private final EnumMap<VehicleType, TreeSet<Integer>> free = new EnumMap<>(VehicleType.class);
private final EnumMap<VehicleType, ReentrantLock> locks = new EnumMap<>(VehicleType.class);
private final ConcurrentHashMap<String, Allocation> byVehicle = new ConcurrentHashMap<>(), byId = new
ConcurrentHashMap<>();
private final AtomicLong seq = new AtomicLong();
public StripedLockAllocator(Map<VehicleType, Integer> cap) {
for (VehicleType t : VehicleType.values()) {
TreeSet<Integer> s = new TreeSet<>();
for (int i = 1; i <= cap.getOrDefault(t, 0); i++) s.add(i);
free.put(t, s); locks.put(t, new ReentrantLock());
}
}
@Override public Allocation allocate(Vehicle v) throws NoSpotAvailableException {
if (v == null) throw new IllegalArgumentException("vehicle is null");
ReentrantLock lock = locks.get(v.type());
lock.lock();
// cars never block motorcycles, EVs etc.
try {
if (byVehicle.containsKey(v.id())) throw new IllegalStateException("already parked: " + v.id());
Integer spot = free.get(v.type()).pollFirst();
if (spot == null) throw new NoSpotAvailableException(v.type());
Allocation a = new Allocation("C-" + seq.incrementAndGet(), v.id(), spot, v.type());
byVehicle.put(v.id(), a); byId.put(a.allocationId(), a);
return a;
} finally { lock.unlock(); }
}
@Override public void release(String id) {
Allocation a = id == null ? null : byId.get(id);
if (a == null) throw new IllegalArgumentException("unknown allocation: " + id);
ReentrantLock lock = locks.get(a.spotType());
lock.lock();
try {
if (byId.remove(id) == null) throw new IllegalArgumentException("already released: " + id);
byVehicle.remove(a.vehicleId());
free.get(a.spotType()).add(a.spotNumber());
} finally { lock.unlock(); }
}
@Override public int availableSpots(VehicleType t) {
ReentrantLock l = locks.get(t); l.lock(); try { return free.get(t).size(); } finally { l.unlock(); }
}
@Override public Optional<Allocation> findAllocation(String vid) { return
Optional.ofNullable(byVehicle.get(vid)); }
}

Why it satisfies the contract: all mutations of one type happen under that type's lock (C3, I1, I3); the double-release
check inside the lock keeps release atomic; maps are concurrent so lock-free queries are safe. It offers higher
throughput than A and B but exactly the same observable behaviour.

Q4. Common contract-testing suite, saboteur implementation and detection
The suite is an abstract JUnit 5 class that only talks to the SpotAllocator interface. Each implementation supplies a
one-line factory; the test cases are never edited.
public abstract class SpotAllocatorContractTest {
protected abstract SpotAllocator create(Map<VehicleType, Integer> capacity);
private SpotAllocator sut;
@BeforeEach void setUp() { sut = create(Map.of(CAR, 2, EV, 1, MOTORCYCLE, 1)); }
@Test void allocate_returnsMatchingTypeAndInRangeSpot() throws Exception {
Allocation a = sut.allocate(new Vehicle("KA01", CAR));
assertNotNull(a);
assertEquals(CAR, a.spotType());
assertTrue(a.spotNumber() >= 1 && a.spotNumber() <= 2);
}
@Test void allocate_picksLowestFreeSpot() throws Exception {
assertEquals(1, sut.allocate(new Vehicle("V1", CAR)).spotNumber());
assertEquals(2, sut.allocate(new Vehicle("V2", CAR)).spotNumber());
}
@Test void allocate_decrementsOnlyItsOwnType() throws Exception {
sut.allocate(new Vehicle("V1", CAR));
assertEquals(1, sut.availableSpots(CAR));
assertEquals(1, sut.availableSpots(EV));
}
@Test void allocate_fullLotThrowsAndLeavesStateUnchanged() throws Exception {
sut.allocate(new Vehicle("E1", EV));
assertThrows(NoSpotAvailableException.class, () -> sut.allocate(new Vehicle("E2", EV)));
assertEquals(0, sut.availableSpots(EV));
assertTrue(sut.findAllocation("E2").isEmpty());
}

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 5


@Test void allocate_typeWithZeroCapacityThrows() {
assertThrows(NoSpotAvailableException.class, () -> sut.allocate(new Vehicle("W1", ACCESSIBLE)));
}
@Test void allocate_nullRejected() {
assertThrows(IllegalArgumentException.class, () -> sut.allocate(null));
}
@Test void allocate_sameVehicleTwiceRejected() throws Exception {
sut.allocate(new Vehicle("V1", CAR));
assertThrows(IllegalStateException.class, () -> sut.allocate(new Vehicle("V1", CAR)));
assertEquals(1, sut.availableSpots(CAR));
}
@Test void release_restoresAvailabilityAndSpotIsReused() throws Exception {
Allocation a = sut.allocate(new Vehicle("V1", CAR));
sut.release(a.allocationId());
assertEquals(2, sut.availableSpots(CAR));
assertTrue(sut.findAllocation("V1").isEmpty());
assertEquals(a.spotNumber(), sut.allocate(new Vehicle("V2", CAR)).spotNumber());
}
@Test void release_unknownOrRepeatedIdRejected() throws Exception {
assertThrows(IllegalArgumentException.class, () -> sut.release("nope"));
Allocation a = sut.allocate(new Vehicle("V1", CAR));
sut.release(a.allocationId());
assertThrows(IllegalArgumentException.class, () -> sut.release(a.allocationId()));
}
@Test void allocate_isThreadSafe() throws Exception {
SpotAllocator big = create(Map.of(CAR, 100));
ExecutorService pool = Executors.newFixedThreadPool(8);
List<Future<Integer>> fs = new ArrayList<>();
for (int i = 0; i < 200; i++) { final int n = i;
fs.add(pool.submit(() -> { try { return big.allocate(new Vehicle("T" + n, CAR)).spotNumber(); }
catch (NoSpotAvailableException e) { return -1; } })); }
Set<Integer> spots = new HashSet<>(); int ok = 0;
for (Future<Integer> f : fs) { int s = f.get(); if (s > 0) { ok++; assertTrue(spots.add(s), "double
booking " + s); } }
pool.shutdown();
assertEquals(100, ok); assertEquals(0, big.availableSpots(CAR));
}
}
class ArrayScanAllocatorTest extends SpotAllocatorContractTest {
protected SpotAllocator create(Map<VehicleType, Integer> c) { return new ArrayScanAllocator(c); } }
class PoolSpotAllocatorTest
extends SpotAllocatorContractTest {
protected SpotAllocator create(Map<VehicleType, Integer> c) { return new PoolSpotAllocator(c); } }
class StripedLockAllocatorTest extends SpotAllocatorContractTest {
protected SpotAllocator create(Map<VehicleType, Integer> c) { return new StripedLockAllocator(c); } }
// expected to FAIL - proves the suite has teeth
class SaboteurAllocatorTest
extends SpotAllocatorContractTest {
protected SpotAllocator create(Map<VehicleType, Integer> c) { return new SaboteurAllocator(c); } }

The saboteur: an implementation that deliberately violates the contract
final class SaboteurAllocator implements SpotAllocator {
private final Map<VehicleType, Integer> cap, used = new EnumMap<>(VehicleType.class);
private final Map<String, Allocation> byVehicle = new HashMap<>();
private int seq;
SaboteurAllocator(Map<VehicleType, Integer> cap) { this.cap = cap; }
public Allocation allocate(Vehicle v) {
int n = used.merge(v.type(), 1, Integer::sum);
if (n > cap.getOrDefault(v.type(), 0)) return null;
// VIOLATION 1: null instead of exception
Allocation a = new Allocation("S-" + (++seq), v.id(), n, v.type());
// VIOLATION 2: no duplicate check
byVehicle.put(v.id(), a);
// VIOLATION 3: NPE for null vehicle (C1)
return a;
}
public void release(String id) { byVehicle.values().removeIf(a -> a.allocationId().equals(id)); }
// VIOLATION 4: spot never returned to the pool, unknown id silently ignored

// ===== Case Study 2 - Online Banking: original hierarchy, redesigned interfaces and tests =====

Page 7


Case Study 2: Online Banking System - Liskov Substitution
Principle
Legacy design used throughout the analysis (amounts in minor units):
class BankAccount {
protected long balance;
public void deposit(long amt) { if (amt <= 0) throw new IllegalArgumentException(); balance += amt; }
public void withdraw(long amt) { if (amt <= 0 || amt > balance) throw new IllegalArgumentException();
balance -= amt; }
public long getBalance()
{ return balance; }
}
class SavingsAccount extends BankAccount {
static final long MIN_BALANCE = 500_00;
@Override public void withdraw(long amt) {
if (balance - amt < MIN_BALANCE) throw new IllegalArgumentException("minimum balance"); // stronger pre
super.withdraw(amt);
}
}
class CurrentAccount extends BankAccount {
static final long OVERDRAFT = 10_000_00;
@Override public void withdraw(long amt) {
if (amt <= 0 || amt > balance + OVERDRAFT) throw new IllegalArgumentException();
// weaker pre
balance -= amt;
}
}
class FixedDepositAccount extends BankAccount {
@Override public void withdraw(long amt) { throw new UnsupportedOperationException("locked until
maturity"); }
@Override public void deposit(long amt) { /* deposits not allowed - silently ignored */ }
}

Q1. Applying the Liskov Substitution Principle to BankAccount and its subclasses
LSP: if S is a subtype of T, then objects of type T can be replaced by objects of type S without breaking the correctness
of the program. Correctness is defined by the contract of T, not by the method signatures. For BankAccount the
contract is:
-

Precondition deposit(amt): amt > 0. Postcondition: balance == old(balance) + amt.

-

Precondition withdraw(amt): 0 < amt <= balance. Postcondition: balance == old(balance) - amt.

-

Invariant: the balance never changes except through deposit / withdraw; failures throw
IllegalArgumentException only.

Applying LSP means every subclass must honour that contract for every caller that was written against BankAccount.
Evaluating the legacy subclasses:
Subclass

Behaviour

LSP verdict

SavingsAccount

Rejects withdrawals that would drop below the
minimum balance

Violates - a caller who met the base precondition (amt
<= balance) is now refused (stronger precondition).

CurrentAccount

Allows withdrawals up to balance + overdraft

Precondition is weaker - acceptable, but the balance
can become negative, so the base invariant must be
restated (balance >= -overdraftLimit).

FixedDepositAccount

withdraw throws, deposit does nothing

Violates - unexpected exception and weakened
postcondition (balance does not change after
deposit).

Conclusion: inheritance from a single BankAccount that promises *every* account can deposit and withdraw is an
incorrect abstraction. LSP forces us either to restate the base contract so that every subtype can honour it, or to split
the abstraction (done in Q4).

Q2. Direction of strengthening and weakening when overriding
Contract element

Allowed in subclass

Why

Banking example

Precondition

Weaken (accept the
same or more inputs)

Callers only know the base
precondition; the subclass must
accept everything they send.

Base: amt <= balance. CurrentAccount:
amt <= balance + overdraft - OK.
SavingsAccount: amt <= balance - 500 NOT OK.

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 8


Contract element

Allowed in subclass

Why

Banking example

Postcondition

Strengthen (promise the
same or more)

Callers rely on the base guarantees
and may rely on more without harm.

Base deposit: balance == old + amt. A
subclass that additionally writes a ledger entry is
fine; one that leaves balance unchanged is
NOT.

Class invariant

Preserve or strengthen

Every inherited method relies on it.

Invariant "balance never negative" cannot be
dropped by CurrentAccount unless the base
states it as balance >=
-overdraftLimit().

Exceptions thrown

Same or narrower set (no Callers only handle documented
new unexpected
exceptions.
exceptions)

UnsupportedOperationException in
withdraw is NOT acceptable.

Return type

Covariant (more specific)
allowed

A more specific object is still the
promised type.

Receipt process() may return
DetailedReceipt.

Parameter types

Contravariant (more
general) allowed

Subclass must accept anything the
base accepted.

Overriding transfer(SavingsAccount) with
transfer(BankAccount) is fine, the reverse
is not.

// precondition: P_sub
// postcondition: Q_sub
//
// withdraw(amt)
//
//

must be implied by
must imply

P_base
Q_base

(P_base
(Q_sub

=>
=>

P_sub)
Q_base)

P_base: 0 < amt <= balance
P_Current: 0 < amt <= balance + overdraft
P_Savings: 0 < amt <= balance - 500

weaker or equal
stronger or equal

base => sub
(OK, weaker)
base =/=> sub (LSP violation)

Q3. The four LSP violation signals in the banking application
Signal 1 - Throwing an unexpected exception in an overridden method
class FixedDepositAccount extends BankAccount {
@Override public void withdraw(long amt) { throw new UnsupportedOperationException("locked until
maturity"); }
}
void payBill(BankAccount acc, long amt) { acc.withdraw(amt); }
// only expects IllegalArgumentException

Why it violates LSP: it adds a new, undocumented exit path (strengthens the precondition to "never" and weakens the
postcondition). Effect: the caller crashes at runtime with an exception it never planned for, and any work done before
the call (e.g. credit to the payee) may be left half done. Fix: do not make FixedDepositAccount a Withdrawable (see
Q4).

Signal 2 - Providing an empty overridden method
class FixedDepositAccount extends BankAccount {
@Override public void deposit(long amt) { /* intentionally empty */ }
}

Why it violates LSP: the base postcondition balance == old + amt is silently broken (postcondition weakened).
Effect: worse than an exception because nothing fails visibly - money simply disappears (shown in the Q5 test). Fix:
remove deposit from the type; empty bodies usually mean the subtype does not have that capability.

Signal 3 - Introducing additional preconditions
class SavingsAccount extends BankAccount {
@Override public void withdraw(long amt) {
if (balance - amt < MIN_BALANCE) throw new IllegalArgumentException("minimum balance");
super.withdraw(amt);
}
}

Why it violates LSP: a caller who verified amt <= balance (the only thing it knows) gets refused. Effect: valid
requests intermittently fail depending on the dynamic type of the account. Fix: express the limit in the *base* contract
through a query - availableToWithdraw() - so that the precondition is amt <= availableToWithdraw() for everyone.

Signal 4 - Using instanceof checks to distinguish subclasses
void transfer(BankAccount from, BankAccount to, long amt) {
if (from instanceof FixedDepositAccount) throw new IllegalStateException("cannot withdraw");
if (to instanceof FixedDepositAccount)
throw new IllegalStateException("cannot deposit");
from.withdraw(amt); to.deposit(amt);
}

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 9


Why it signals a violation: the client has to know the concrete types, meaning the subtypes are not substitutable.
Effect: the Open/Closed Principle is also lost - every new account type (e.g. RecurringDepositAccount) forces edits
in every client containing such checks. Fix: model capabilities as separate types so that the compiler, not an
instanceof, rejects illegal combinations.
Signal

Contract element broken

Failure mode

Detection

Unexpected exception

Exception contract / postcondition

Loud crash, half-finished
transaction

Contract test withdraw within
limit

Empty override

Postcondition

Silent data loss

Balance conservation test

Extra precondition

Precondition (strengthened)

Valid requests rejected

Test that base-valid inputs
succeed on every subtype

instanceof checks

Substitutability itself

Clients coupled to subtypes, OCP
broken

Code review / static analysis

Q4. Redesigned hierarchy: substitutable accounts
Instead of one fat BankAccount, split behaviour into small capability interfaces (Interface Segregation) and let each
account implement only what it can honour. The withdrawal limit becomes part of the contract through
availableToWithdraw().
public interface Account

{ String id(); long balance(); }

public interface Depositable extends Account {
/** @pre amt > 0
@post balance() == old balance() + amt
@throws IllegalArgumentException if amt <= 0 */
void deposit(long amt);
}
public interface Withdrawable extends Account {
/** @post result >= 0 (pure query) */
long availableToWithdraw();
/** @pre 0 < amt <= availableToWithdraw()
@post balance() == old balance() - amt
* @throws IllegalArgumentException if precondition fails (the ONLY exception allowed) */
void withdraw(long amt);
}
public interface Maturable extends Account {
LocalDate maturityDate();
/** @pre !today.isBefore(maturityDate()) @post returns payout >= principal and balance() == 0
* @throws IllegalArgumentException if matured date not reached */
long closeAtMaturity(LocalDate today);
}
abstract class AbstractAccount implements Account {
private final String id; protected long balance;
protected AbstractAccount(String id, long opening) { this.id = id; this.balance = opening; }
public String id() { return id; } public long balance() { return balance; }
protected static void positive(long amt) { if (amt <= 0) throw new IllegalArgumentException("amount must be
> 0"); }
}
public final class SavingsAccount extends AbstractAccount implements Depositable, Withdrawable {
static final long MIN_BALANCE = 500_00;
public SavingsAccount(String id, long opening) { super(id, opening); }
public void deposit(long amt) { positive(amt); balance += amt; }
public long availableToWithdraw() { return Math.max(0, balance - MIN_BALANCE); } // rule lives in contract
public void withdraw(long amt) {
positive(amt);
if (amt > availableToWithdraw()) throw new IllegalArgumentException("exceeds available");
balance -= amt;
}
}
public final class CurrentAccount extends AbstractAccount implements Depositable, Withdrawable {
static final long OVERDRAFT = 10_000_00;
public CurrentAccount(String id, long opening) { super(id, opening); }
public void deposit(long amt) { positive(amt); balance += amt; }
public long availableToWithdraw() { return balance + OVERDRAFT; }
public void withdraw(long amt) {
positive(amt);
if (amt > availableToWithdraw()) throw new IllegalArgumentException("exceeds available");
balance -= amt;
}
}
public final class FixedDepositAccount extends AbstractAccount implements Maturable {
private final LocalDate maturity; private final long interest;
public FixedDepositAccount(String id, long principal, long interest, LocalDate maturity) {
super(id, principal); this.interest = interest; this.maturity = maturity;
}
public LocalDate maturityDate() { return maturity; }

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 10


public long closeAtMaturity(LocalDate today) {
if (today.isBefore(maturity)) throw new IllegalArgumentException("not matured");
long payout = balance + interest; balance = 0; return payout;
}
}
public final class TransferService {
public void transfer(Withdrawable from, Depositable to, long amt) {
// no instanceof, no surprises
if (amt <= 0 || amt > from.availableToWithdraw()) throw new IllegalArgumentException("invalid
transfer");
from.withdraw(amt); to.deposit(amt);
}
}

Result: Savings and Current are fully substitutable wherever Withdrawable / Depositable is expected.
FixedDepositAccount no longer pretends to be withdrawable, so passing it to transfer is a compile-time error
instead of a runtime surprise. Adding RecurringDepositAccount needs no change in TransferService. The invariant
availableToWithdraw() >= 0 holds for every Withdrawable.

Q5. Test cases for substitutability and the effect of an LSP violation
(a) Contract tests that every Withdrawable / Depositable must pass
abstract class WithdrawableContractTest {
protected abstract Withdrawable create(long opening);

// each subtype supplies a factory

@Test void withdrawWithinLimit_reducesBalanceExactly() {
Withdrawable a = create(5_000_00);
long before = a.balance(), amt = Math.min(1_000_00, a.availableToWithdraw());
a.withdraw(amt);
assertEquals(before - amt, a.balance());
}
@Test void withdrawExactlyAvailable_isAccepted() {
Withdrawable a = create(5_000_00);
assertDoesNotThrow(() -> a.withdraw(a.availableToWithdraw()));
}
@Test void withdrawBeyondLimit_throwsOnlyIllegalArgument() {
Withdrawable a = create(5_000_00);
assertThrows(IllegalArgumentException.class, () -> a.withdraw(a.availableToWithdraw() + 1));
}
@Test void withdrawNonPositive_throwsIllegalArgument() {
assertThrows(IllegalArgumentException.class, () -> create(5_000_00).withdraw(0));
}
@Test void failedWithdraw_doesNotChangeBalance() {
Withdrawable a = create(5_000_00); long b = a.balance();
assertThrows(IllegalArgumentException.class, () -> a.withdraw(a.availableToWithdraw() + 1));
assertEquals(b, a.balance());
}
@Test void availableToWithdraw_neverNegative() { assertTrue(create(0).availableToWithdraw() >= 0); }
}
class SavingsContractTest extends WithdrawableContractTest {
protected Withdrawable create(long o) { return new SavingsAccount("S", o); } }
class CurrentContractTest extends WithdrawableContractTest {
protected Withdrawable create(long o) { return new CurrentAccount("C", o); } }
abstract class DepositableContractTest {
protected abstract Depositable create(long opening);
@Test void deposit_increasesBalanceExactly() {
Depositable a = create(1_000_00); a.deposit(250_00); assertEquals(1_250_00, a.balance()); }
@Test void depositNonPositive_rejected() {
assertThrows(IllegalArgumentException.class, () -> create(1_000_00).deposit(-1)); }
}

(b) Demonstrating how a violation hurts the calling application (legacy design)
@Test void legacyTransferToFixedDeposit_destroysMoney() {
BankAccount savings = new SavingsAccount(); savings.deposit(10_000_00);
BankAccount fd
= new FixedDepositAccount();
// deposit() is an empty method
long totalBefore = savings.getBalance() + fd.getBalance();
legacyTransfer(savings, fd, 2_000_00);

// client written against BankAccount

long totalAfter = savings.getBalance() + fd.getBalance();
assertEquals(totalBefore, totalAfter);
// FAILS: expected <1000000> but was <800000>

(Rs 2,000 vanished)
}

// ===== Case Study 3 - University Course Registration: records, role interfaces, services and tests =====

All pass; TransferService works for any
Withdrawable and Depositable.

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 12


Case Study 3: University Course Registration - Interfaces,
Abstract and Sealed Classes
Supporting types used in the examples:
public record Student(String id, Set<String> completedCourses) { }
public record Enrollment(String studentId, String courseCode) { }
public enum Grade { A, B, C, D, F, PASS, FAIL }

Q1. Interfaces vs abstract classes vs sealed classes
Aspect

Interface

Abstract class

Sealed class / interface

Purpose

Declares a capability / role
(what), independent of lineage

Shares state and partial
implementation among closely
related classes (is-a)

Declares a closed set of permitted
subtypes (the whole family is known)

State

No instance state (constants
only)

Fields, constructors allowed

Whatever the sealed type itself is (class,
abstract class or interface)

Multiple
inheritance

A class may implement many

Single inheritance only

Permitted subclasses may still implement
many interfaces

Extensibility

Open - anyone may implement

Open - anyone may extend

Closed - only classes in permits (each
final, sealed or non-sealed)

Compiler help

None for completeness

None for completeness

Exhaustive switch without default

Cost of change

Adding a method breaks all
implementers (unless default)

Adding a concrete method is cheap;
changing fields ripples to all
subclasses

Adding a subtype forces a compile error at
every exhaustive switch - cost is visible
and immediate

Course example

Registerable, Assessable,
PrerequisiteCheckable

AbstractCourse holding code,
title, credits and shared
validation

sealed interface Course
permits RegularCourse,
LabCourse, ElectiveCourse,
ResearchCourse

public interface Registerable { int capacity(); }
// role
abstract class AbstractCourse {
// shared implementation
protected final String code, title; protected final int credits;
protected AbstractCourse(String code, String title, int credits) {
if (credits <= 0) throw new IllegalArgumentException("credits");
this.code = code; this.title = title; this.credits = credits;
}
}
public sealed interface Course permits RegularCourse, LabCourse, ElectiveCourse, ResearchCourse { } // closed

Rule of thumb: interface for *what a thing can do*, abstract class for *code that really is shared*, sealed type for *a
family whose members must stay under the architect's control*.

Q2. Role-based interfaces
/** Role: can be taken by students through open registration.
* @pre enrolled >= 0
@post hasSeat(e) == (e < capacity()) */
public interface Registerable {
int capacity();
default boolean hasSeat(int enrolled) { return enrolled < capacity(); }
}
/** Role: can produce a grade from marks.
* @pre 0 <= marks <= 100
@post result != null; higher marks never give a lower grade */
public interface Assessable { Grade grade(int marks); }
/** Role: has entry requirements. @post isSatisfiedBy(s) <=> s has completed ALL prerequisites */
public interface PrerequisiteCheckable {
Set<String> prerequisites();
default boolean isSatisfiedBy(Student s) { return s.completedCourses().containsAll(prerequisites()); }
}

How each course type composes roles:
Course type

Registerable

Assessable

PrerequisiteCheckable

RegularCourse

Yes

Yes (letter grade)

Yes

LabCourse

Yes (small capacity)

Yes (practical-weighted)

Yes (theory course first)

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 13


Course type

Registerable

Assessable

PrerequisiteCheckable

ElectiveCourse

Yes

Yes (pass/fail)

No - open to all, so no stub
method needed

ResearchCourse

No - supervisor approval, not open
registration

Yes (supervisor mark)

Yes

How role interfaces improve flexibility: (1) a class implements only the roles it truly plays, so there are no empty or
exception-throwing stubs (LSP); (2) services depend on the narrowest role they need - RegistrationService takes a
Registerable, not a whole course; (3) new roles (e.g. Waitlistable) can be added without touching existing course
classes; (4) a class can combine roles freely, which an abstract base class cannot do; (5) a test can supply a lambda
for one role.

Q3. Interface Segregation Principle: redesigning the existing hierarchy
Before - one abstract class / fat interface forcing every course to implement everything:
abstract class Course {
abstract boolean hasSeat(int enrolled);
abstract Grade grade(int marks);
abstract Set<String> prerequisites();
abstract void assignSupervisor(String faculty);
abstract int labHours();
}
class ElectiveCourse extends Course {
Set<String> prerequisites() { return Set.of(); }
// meaningless stub
void assignSupervisor(String f) { throw new UnsupportedOperationException(); }
// LSP violation
int labHours() { return 0; }
// meaningless stub
...
}

Every clause of the fat interface couples *all* clients to *all* methods: a change to labHours() recompiles and retests
electives, and a test for registration needs a fully built course.
After - segregated interfaces, services depend only on what they use:
public final class RegistrationService {
/** Course has entry requirements. */
public <C extends Registerable & PrerequisiteCheckable> Enrollment enroll(Student s, C course, String code,
int enrolled) {
if (!course.isSatisfiedBy(s))
throw new IllegalStateException("prerequisites missing");
if (!course.hasSeat(enrolled))
throw new IllegalStateException("course full");
return new Enrollment(s.id(), code);
}
/** Course without prerequisites (e.g. electives); named differently because the two overloads share one
erasure. */
public Enrollment enrollOpen(Student s, Registerable course, String code, int enrolled) {
if (!course.hasSeat(enrolled)) throw new IllegalStateException("course full");
return new Enrollment(s.id(), code);
}
}
public final class GradingService {
public Grade grade(Assessable course, int marks) { return course.grade(marks); }
}

Unit-testing benefit: small interfaces can be satisfied by one-line fakes - no database, no full course object:
@Test void blockedWhenPrerequisitesMissing() {
PrerequisiteCheckable needsCs101 = () -> Set.of("CS101");
// lambda: one abstract method
assertFalse(needsCs101.isSatisfiedBy(new Student("S1", Set.of())));
assertTrue (needsCs101.isSatisfiedBy(new Student("S2", Set.of("CS101", "MA101"))));
}
@Test void fullCourseRejected() {
Registerable tiny = () -> 1;
assertTrue (tiny.hasSeat(0));
assertFalse(tiny.hasSeat(1));
}
@Test void gradingServiceUsesOnlyAssessable() {
Assessable passMark = m -> m >= 40 ? Grade.PASS : Grade.FAIL;
assertEquals(Grade.FAIL, new GradingService().grade(passMark, 39));
}

Testing aspect

Fat interface / base class

Segregated role interfaces

Test double needed

Mock/stub all methods

Lambda for the one role under test

Tests affected by a change

Every test using Course

Only tests of the changed role

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 14


Testing aspect

Fat interface / base class

Segregated role interfaces

Setup effort

Build a full course object

One line

Failure localisation

Hard - many reasons to fail

Easy - one responsibility per test

Q4. Sealed class hierarchy for the course types
public sealed interface Course permits RegularCourse, LabCourse, ElectiveCourse, ResearchCourse {
String code(); String title(); int credits();
}
public record RegularCourse(String code, String title, int credits, int capacity, Set<String> prerequisites)
implements Course, Registerable, Assessable, PrerequisiteCheckable {
public Grade grade(int m) { return m >= 85 ? Grade.A : m >= 70 ? Grade.B : m >= 55 ? Grade.C : m >= 40 ?
Grade.D : Grade.F; }
}
public record LabCourse(String code, String title, int credits, int capacity, int labHours, Set<String>
prerequisites)
implements Course, Registerable, Assessable, PrerequisiteCheckable {
public Grade grade(int m) { return m >= 50 ? (m >= 80 ? Grade.A : Grade.B) : Grade.F; }
}
public record ElectiveCourse(String code, String title, int credits, int capacity)
implements Course, Registerable, Assessable {
public Grade grade(int m) { return m >= 40 ? Grade.PASS : Grade.FAIL; }
}
public record ResearchCourse(String code, String title, int credits, String supervisor, Set<String>
prerequisites)
implements Course, Assessable, PrerequisiteCheckable {
public Grade grade(int m) { return m >= 50 ? Grade.PASS : Grade.FAIL; }
}
// exhaustive switch - no default branch, the compiler proves every course type is handled
static int feeFor(Course c) {
return switch (c) {
case RegularCourse r -> r.credits() * 1000;
case LabCourse
l -> l.credits() * 1000 + l.labHours() * 50;
case ElectiveCourse e -> e.credits() * 900;
case ResearchCourse r -> r.credits() * 1500;
};
}

How sealed types establish closed contracts:
-

The set of subtypes is part of the contract. permits tells every reader and the compiler that Course has exactly
four variants; nobody outside the package/module can add a fifth that violates assumptions.

-


// ===== Case Study 4 - E-Commerce Payment Processing: processors and contract tests =====
6-8 files changed

1 new file + 2-3 switch branches

Conclusion: use role interfaces for behaviour (low coupling, easy tests), a sealed interface for the closed family of
course kinds (cheap, compiler-checked change), and reserve abstract classes for genuinely shared implementation
code only. This minimises the cost of change while keeping every contract explicit.

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 16


Case Study 4: E-Commerce Order Processing - Contract Testing
and Debugging
Supporting types (amounts in paise; INR only):
public enum PaymentStatus { SUCCESS, DECLINED, PENDING }
public record PaymentRequest(String orderId, long amount, String currency, String instrument) { }
public record PaymentResult(PaymentStatus status, String txnId, long amount, String reason) { }
public enum Outcome { APPROVED, DECLINED, TIMEOUT }
// what the bank/gateway answers
public interface Gateway { Outcome call(PaymentRequest r); }
// injected - fake in tests

Q1. Preconditions, postconditions and invariants of PaymentProcessor
public interface PaymentProcessor {
PaymentResult charge(PaymentRequest request);
PaymentResult refund(String txnId, long amount);
long netCaptured();
}

// idempotent per orderId
// total captured minus total refunded

Kind

Operation

Clause

Precondition

charge

P1: request != null. P2: orderId non-blank. P3: 0 < amount <= maxAmount() of the
instrument (credit card 2,00,000; UPI 1,00,000; net banking 10,00,000 rupees). P4: currency is
"INR". P5: instrument is syntactically valid for the method (Luhn-valid card number, name@bank
UPI id, known bank code).

Precondition

refund

P6: txnId refers to a SUCCESS charge. P7: 0 < amount <= captured - alreadyRefunded
for that transaction.

Postcondition

charge

Q1: result non-null, status is exactly one of SUCCESS / DECLINED / PENDING. Q2: SUCCESS =>
non-blank, unique txnId and result.amount == request.amount. Q3: DECLINED => txnId
== null, non-blank reason, nothing captured. Q4: gateway decline or timeout is never an
exception: DECLINED / PENDING instead. Q5: charging the same orderId again returns the same
result (idempotent) and never double-captures.

Postcondition

refund

Q6: returns SUCCESS with a new txnId; netCaptured() decreases by exactly amount.

Invariant

all

I1: netCaptured() >= 0 and totalRefunded(txn) <= captured(txn). I2: transaction ids
are unique. I3: one orderId maps to at most one successful capture. I4: netCaptured() equals
the sum of SUCCESS charges minus refunds. I5: a SUCCESS result is never later changed to
another status.

General

all

Only IllegalArgumentException for violated preconditions; no other runtime exception may
escape; thread-safe.

Q2. Credit Card, UPI and Net Banking implementations
A template base class implements the common contract once (validation, idempotency, ledger, status mapping). Each
payment method only supplies what differs: its limit, its instrument syntax and its gateway. The public methods are
final, so a subclass cannot weaken the contract.
public abstract class AbstractPaymentProcessor implements PaymentProcessor {
private final Map<String, PaymentResult> byOrder = new ConcurrentHashMap<>();
private final Map<String, PaymentResult> byTxn = new ConcurrentHashMap<>();
private final Map<String, Long> refunded = new ConcurrentHashMap<>();
private final AtomicLong seq = new AtomicLong(), net = new AtomicLong();
private final String prefix; private final Gateway gateway;
protected AbstractPaymentProcessor(String prefix, Gateway gateway) { this.prefix = prefix; this.gateway =
gateway; }
protected abstract long maxAmount();
// in paise
protected abstract boolean validInstrument(String instrument);
@Override public final PaymentResult charge(PaymentRequest r) {
if (r == null) throw new IllegalArgumentException("request is null");
// P1
if (r.orderId() == null || r.orderId().isBlank()) throw new IllegalArgumentException("orderId"); // P2
if (r.amount() <= 0 || r.amount() > maxAmount()) throw new IllegalArgumentException("amount");
// P3
if (!"INR".equals(r.currency())) throw new IllegalArgumentException("currency");
// P4
if (r.instrument() == null || !validInstrument(r.instrument())) throw new
IllegalArgumentException("instrument");
// Q5 idempotent
return byOrder.computeIfAbsent(r.orderId(), id -> {
Outcome o = gateway.call(r);
switch (o) {
case APPROVED: {
String txn = prefix + "-" + seq.incrementAndGet();
// Q2 unique

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 17


PaymentResult ok = new PaymentResult(PaymentStatus.SUCCESS, txn, r.amount(), "approved");
byTxn.put(txn, ok); net.addAndGet(r.amount()); return ok;
}
// Q3
case DECLINED: return new PaymentResult(PaymentStatus.DECLINED, null, r.amount(), "declined by
bank");
// Q4
default:
return new PaymentResult(PaymentStatus.PENDING, null, r.amount(), "gateway
timeout");
}
});
}
@Override public final PaymentResult refund(String txnId, long amount) {
PaymentResult orig = txnId == null ? null : byTxn.get(txnId);
if (orig == null) throw new IllegalArgumentException("unknown or unsuccessful txn");
// P6
synchronized (this) {
long done = refunded.getOrDefault(txnId, 0L);
// P7
if (amount <= 0 || amount > orig.amount() - done) throw new IllegalArgumentException("refund
amount");
refunded.put(txnId, done + amount); net.addAndGet(-amount);
// Q6, I1
}
return new PaymentResult(PaymentStatus.SUCCESS, "R-" + seq.incrementAndGet(), amount, "refunded");
}
@Override public final long netCaptured() { return net.get(); }
}
public final class CreditCardProcessor extends AbstractPaymentProcessor {
public CreditCardProcessor(Gateway g) { super("CC", g); }
protected long maxAmount() { return 200_000_00L; }
protected boolean validInstrument(String n) {
// 16 digits and Luhn checksum
if (!n.matches("\\d{16}")) return false;
int sum = 0;
for (int i = 0; i < 16; i++) {
int d = n.charAt(15 - i) - '0';
if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9; }
sum += d;
}
return sum % 10 == 0;
}
}
public final class UpiProcessor extends AbstractPaymentProcessor {
public UpiProcessor(Gateway g) { super("UPI", g); }
protected long maxAmount() { return 100_000_00L; }
protected boolean validInstrument(String vpa) { return vpa.matches("[A-Za-z0-9._-]{2,}@[A-Za-z]{2,}"); }
}
public final class NetBankingProcessor extends AbstractPaymentProcessor {
private static final Set<String> BANKS = Set.of("SBIN", "HDFC", "ICIC", "UTIB");
public NetBankingProcessor(Gateway g) { super("NB", g); }
protected long maxAmount() { return 1_000_000_00L; }
protected boolean validInstrument(String bankCode) { return BANKS.contains(bankCode); }
}

Processor

Varies in

How the contract is satisfied

CreditCardProcessor

Limit 2,00,000; Luhn-checked 16-digit
card

P3/P5 enforced by maxAmount and validInstrument;
everything else inherited from the final template methods, so
Q1-Q6 and I1-I5 hold.

UpiProcessor

Limit 1,00,000; name@bank virtual
payment address

Same template; only the stricter limit and format check differ
(preconditions may differ per method as the contract parameterises
them).

NetBankingProcessor

Limit 10,00,000; whitelisted bank code

Same template; slow banks typically yield TIMEOUT, which the
template maps to PENDING instead of an exception (Q4).

Q3. Reusable contract-testing suite (executed unchanged against every implementation)
The suite is a parameterised JUnit 5 test. Each implementation is described by a small Fixture (a factory plus a few
valid sample values); the test methods never mention a concrete class, so adding a new payment method only adds a
fixture.
record Fixture(String name, Function<Gateway, PaymentProcessor> factory, String validInstrument, long max) {
public String toString() { return name; } }
class PaymentProcessorContractTest {
static Stream<Fixture> impls() { return Stream.of(
new Fixture("CreditCard", CreditCardProcessor::new, "4111111111111111", 200_000_00L),
new Fixture("UPI",
UpiProcessor::new,
"alice@okbank",
100_000_00L),
new Fixture("NetBanking", NetBankingProcessor::new, "HDFC",
1_000_000_00L)); }
// add: new Fixture("Wallet", WalletProcessor::new, ...) - no test code changes

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 18


static final Gateway APPROVE = r -> Outcome.APPROVED, DECLINE = r -> Outcome.DECLINED, SLOW = r ->
Outcome.TIMEOUT;
static PaymentRequest req(Fixture f, String order, long amt) { return new PaymentRequest(order, amt, "INR",
f.validInstrument()); }
@ParameterizedTest @MethodSource("impls") void approvedCharge_hasUniqueTxnAndSameAmount(Fixture f) {
PaymentProcessor p = f.factory().apply(APPROVE);
PaymentResult a = p.charge(req(f, "O1", 500_00)), b = p.charge(req(f, "O2", 700_00));
assertEquals(PaymentStatus.SUCCESS, a.status());
assertEquals(500_00, a.amount());
assertNotNull(a.txnId()); assertNotEquals(a.txnId(), b.txnId());
assertEquals(1200_00, p.netCaptured());
}
@ParameterizedTest @MethodSource("impls") void
declinedCharge_isStatusNotException_andCapturesNothing(Fixture f) {
PaymentProcessor p = f.factory().apply(DECLINE);
PaymentResult r = assertDoesNotThrow(() -> p.charge(req(f, "O1", 500_00)));
assertEquals(PaymentStatus.DECLINED, r.status());
assertNull(r.txnId()); assertFalse(r.reason().isBlank()); assertEquals(0, p.netCaptured());
}
@ParameterizedTest @MethodSource("impls") void gatewayTimeout_isPending(Fixture f) {
assertEquals(PaymentStatus.PENDING, f.factory().apply(SLOW).charge(req(f, "O1", 1_00)).status());
}
@ParameterizedTest @MethodSource("impls") void sameOrderTwice_isIdempotent(Fixture f) {
PaymentProcessor p = f.factory().apply(APPROVE);
assertEquals(p.charge(req(f, "O1", 500_00)), p.charge(req(f, "O1", 500_00)));
assertEquals(500_00, p.netCaptured());
}
@ParameterizedTest @MethodSource("impls") void invalidAmounts_rejected(Fixture f) {
PaymentProcessor p = f.factory().apply(APPROVE);
for (long bad : new long[]{ 0, -1, Long.MIN_VALUE, f.max() + 1 })
assertThrows(IllegalArgumentException.class, () -> p.charge(req(f, "O" + bad, bad)));
assertEquals(0, p.netCaptured());
}
@ParameterizedTest @MethodSource("impls") void nullOrBadRequest_rejectedWithIllegalArgument(Fixture f) {
PaymentProcessor p = f.factory().apply(APPROVE);
assertThrows(IllegalArgumentException.class, () -> p.charge(null));
assertThrows(IllegalArgumentException.class, () -> p.charge(new PaymentRequest(" ", 1_00, "INR",
f.validInstrument())));
assertThrows(IllegalArgumentException.class, () -> p.charge(new PaymentRequest("O", 1_00, "USD",
f.validInstrument())));
assertThrows(IllegalArgumentException.class, () -> p.charge(new PaymentRequest("O", 1_00, "INR",
"garbage")));
}
@ParameterizedTest @MethodSource("impls") void refund_reducesNetExactly_andCannotExceedCapture(Fixture f) {
PaymentProcessor p = f.factory().apply(APPROVE);

// ===== Case Study 5 - Hospital Management: code examples and redesigned components =====
Connection c = DriverManager.getConnection("jdbc:mysql://hospital/db");
// persistence
c.createStatement().execute("INSERT INTO patient VALUES ('" + id + "','" + name + "')");
new SmsGateway().send(phone, "Welcome " + name);
// notification
}
public double bill(Patient p, String service, String payMode) {
double amt;
if (service.equals("CONSULT")) amt = 500;
// conditional per service
else if (service.equals("XRAY")) amt = 1200;
else if (service.equals("MRI")) amt = 6500;
else throw new IllegalArgumentException();
if (payMode.equals("CASH")) { /* ... */ }
// conditional per payment method
else if (payMode.equals("CARD")) { new CardGateway().charge(p, amt); }
else if (payMode.equals("INSURANCE")) { new StarHealthApi().claim(p, amt); } // hard-wired integration
return amt;
}
}

Q1. Major sources of coupling and why they raise the cost of change
Source of coupling

Where it appears

Why it makes change expensive

Concrete construction (new
SmsGateway(), new
CardGateway())

Services create their own
collaborators

Changing a vendor means editing the business class; classes
cannot be tested without the real gateway.

Type-code conditionals (if
service.equals(...), if
payMode.equals(...))

Billing, scheduling, reporting each
repeat the same if/else chain

A new service or payment method means finding and editing
every chain (shotgun surgery); one missed branch is a defect.

God class / multiple
responsibilities

HospitalManager validates,
persists, notifies, bills

Unrelated changes (e.g. new SMS text and new tax rule) hit the
same file - merge conflicts and regressions.

Fat interfaces

HospitalService with
book(), bill(),
prescribe(), report(),
scheduleSurgery()

Every new method breaks all implementers; classes implement
irrelevant methods with stubs.

Direct database / SQL access in JDBC calls inside services
business code

Schema change ripples into all services; unit tests need a live
DB.

Hard-wired external
integrations

Insurance and lab APIs called
directly

Each new provider alters core code; provider outages break
core flows.

Temporal / implicit coupling

Methods must be called in a fixed
order (register, then bill, then
report)

Undocumented order leads to subtle bugs when workflows
change.

Shared mutable global state
(singletons, static fields)

Static currentPatient, cache
maps

Hidden dependencies; tests interfere with each other.

Effect on the cost of change. Cost of a change is roughly *(number of places that must be understood and edited) x
(effort to understand + edit + retest each)*. Coupling inflates both factors: (1) a ripple effect - a change to one class
forces changes in dependents; (2) regression risk - because the touched classes serve several features, the whole
feature set must be retested; (3) slow feedback - tests need databases and gateways; (4) fear of change developers copy-paste instead of refactoring, increasing duplication. The case study confirms the symptom: adding a
feature touches multiple classes and yields regression defects.

Q2. Applying SRP and OCP to patient registration and billing
Single Responsibility Principle: split registerPatient into one reason-to-change per class and make a thin
orchestrator.
// rules change -> only this
public interface PatientValidator
public interface PatientIdGenerator

{ void validate(NewPatient p); }
{ String next(); }

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 22


public interface PatientRepository
public interface Notifier

{ Patient save(Patient p); Optional<Patient> findById(String id); }
{ void send(String to, String message); }

public final class PatientRegistrationService {
private final PatientValidator validator; private final PatientIdGenerator ids;
private final PatientRepository repo;
private final Notifier notifier;
public PatientRegistrationService(PatientValidator v, PatientIdGenerator i, PatientRepository r, Notifier
n) {
this.validator = v; this.ids = i; this.repo = r; this.notifier = n;
}
public Patient register(NewPatient np) {
validator.validate(np);
Patient saved = repo.save(new Patient(ids.next(), np.name(), np.phone(), np.department()));
notifier.send(saved.phone(), "Welcome " + saved.name());
return saved;
}
}

Open/Closed Principle: billing is closed for modification and open for extension through chargeable-service
abstractions; a new service is a new class, not an edit to an if chain.
public interface ChargeableService {
String code();
// "CONSULT", "XRAY", "MRI", ...
long baseCharge(Patient p);
// paise
}
public record Consultation() implements ChargeableService {
public String code() { return "CONSULT"; } public long baseCharge(Patient p) { return 500_00; } }
public record XRay() implements ChargeableService {
public String code() { return "XRAY"; }
public long baseCharge(Patient p) { return 1_200_00; } }
public record Mri() implements ChargeableService {
public String code() { return "MRI"; }
public long baseCharge(Patient p) { return 6_500_00; } }
// discounts, tax, senior citizen
public interface PricingRule { long adjust(Patient p, ChargeableService s, long amount); }
public record GstRule(int percent) implements PricingRule {
public long adjust(Patient p, ChargeableService s, long a) { return a + a * percent / 100; } }
public record SeniorDiscountRule() implements PricingRule {
public long adjust(Patient p, ChargeableService s, long a) { return p.age() >= 60 ? a * 90 / 100 : a; } }
public final class BillingService {
private final List<PricingRule> rules;
public BillingService(List<PricingRule> rules) { this.rules = List.copyOf(rules); }
// never changes when services/rules are added
public long invoiceAmount(Patient p, ChargeableService s) {
long amount = s.baseCharge(p);
for (PricingRule r : rules) amount = r.adjust(p, s, amount);
return amount;
}
}

Result: adding a TeleconsultService or a festival-discount rule is one new class plus one line in the composition
root; PatientRegistrationService and BillingService are untouched and their existing tests remain valid.

Q3. LSP and ISP for diagnostic and medical service modules
Problem: one fat MedicalService forces RadiologyService and LabService to implement prescribe() and
scheduleSurgery() - usually as exceptions or empty methods, which are LSP violations.
// BEFORE
interface MedicalService { void book(Patient p); Report perform(Patient p); Prescription prescribe(Patient p);
void scheduleSurgery(Patient p); }
class RadiologyService implements MedicalService {
public Prescription prescribe(Patient p)
{ throw new UnsupportedOperationException(); }
// LSP violation
// empty override
public void scheduleSurgery(Patient p)
{ }
...
}
// AFTER - small role interfaces with explicit contracts (ISP)
// @pre slot in the future @post appointment confirmed
public interface Bookable
{ Appointment book(Patient p, LocalDateTime slot); }
// @pre patient has an active booking @post report != null
public interface Diagnostic
{ Report perform(Patient p); }
public interface Prescribing { Prescription prescribe(Patient p, Diagnosis d); }
public interface Operable
{ SurgeryPlan scheduleSurgery(Patient p, LocalDate date); }
public interface Billable
{ long charge(Patient p); }
public final class RadiologyService implements Bookable, Diagnostic, Billable { /* no prescribe, no surgery */
}
public final class LabService
implements Bookable, Diagnostic, Billable { /* ... */ }
public final class ConsultationService implements Bookable, Prescribing, Billable { /* ... */ }
public final class SurgeryService
implements Bookable, Operable, Billable { /* ... */ }

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 23


// Clients depend only on the role they need and work with ANY implementation (LSP)
public final class ReportingService {
public List<Report> runAll(List<? extends Diagnostic> services, Patient p) {
List<Report> out = new ArrayList<>();
// radiology, lab, future ECG - all substitutable
for (Diagnostic d : services) out.add(d.perform(p));
return out;
}
}
public final class FrontDesk {
public Appointment schedule(Bookable service, Patient p, LocalDateTime slot) { return service.book(p,
slot); }
}

Principle

What it fixes here

Benefit

ISP

No service is forced to implement methods it cannot support

Smaller interfaces change less often; mocks are
one-liners.

LSP

Every Diagnostic honours the same contract (perform
returns a non-null report for a booked patient, throws only
IllegalStateException if not booked)

ReportingService has no instanceof, no
try/catch for
UnsupportedOperationException; adding
EcgService needs no client change.

// Contract test run against every Diagnostic implementation
abstract class DiagnosticContractTest {
protected abstract Diagnostic create();
protected abstract Patient bookedPatient();
@Test void perform_returnsReportForBookedPatient() { assertNotNull(create().perform(bookedPatient())); }
@Test void perform_withoutBooking_throwsIllegalState() {
assertThrows(IllegalStateException.class, () -> create().perform(new Patient("P0", "x", "0", "GEN",
30))); }
}

Q4. Dependency Inversion with Strategy, Factory and Observer
Dependency Inversion Principle: high-level policy (billing, booking workflow) depends on abstractions; low-level
details (gateways, SMS, insurers) implement them and are injected from outside.

Strategy - interchangeable payment methods
public interface PaymentStrategy {
String mode();
// "CASH", "CARD", "INSURANCE", ...
// @pre amount > 0 @post receipt.amount == amount or exception documented
PaymentReceipt pay(Patient p, long amount);
}
public final class CashPayment implements PaymentStrategy {
public String mode() { return "CASH"; }
public PaymentReceipt pay(Patient p, long a) { return new PaymentReceipt("CASH-" + p.id(), a); } }
public final class CardPayment implements PaymentStrategy {
private final CardGateway gateway;
// injected abstraction
public CardPayment(CardGateway g) { this.gateway = g; }
public String mode() { return "CARD"; }
public PaymentReceipt pay(Patient p, long a) { return gateway.charge(p, a); } }
public final class InsurancePayment implements PaymentStrategy {
private final InsuranceProvider provider;
// StarHealth, HDFC Ergo ... behind one interface
public InsurancePayment(InsuranceProvider ip) { this.provider = ip; }
public String mode() { return "INSURANCE"; }
public PaymentReceipt pay(Patient p, long a) { return provider.claim(p, a); } }
public final class CheckoutService {
// no if/else on payment mode anywhere
private final BillingService billing; private final PaymentStrategyFactory factory;
public CheckoutService(BillingService b, PaymentStrategyFactory f) { this.billing = b; this.factory = f; }
public PaymentReceipt checkout(Patient p, ChargeableService s, String mode) {
return factory.forMode(mode).pay(p, billing.invoiceAmount(p, s));
}
}

Factory - creation of strategies and department services in one place
public final class PaymentStrategyFactory {
private final Map<String, PaymentStrategy> byMode = new HashMap<>();
// new method = new bean, no edit here
public PaymentStrategyFactory(Collection<PaymentStrategy> strategies) {
for (PaymentStrategy s : strategies) byMode.put(s.mode(), s);
}
public PaymentStrategy forMode(String mode) {
PaymentStrategy s = byMode.get(mode);
if (s == null) throw new IllegalArgumentException("unsupported payment mode: " + mode);
return s;
}
}

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 24


// Cardiology, Radiology, Oncology ...
public final class DepartmentServiceFactory {
private final Map<String, Supplier<? extends Bookable>> registry = new HashMap<>();
public void register(String dept, Supplier<? extends Bookable> maker) { registry.put(dept, maker); }
public Bookable create(String dept) {
Supplier<? extends Bookable> m = registry.get(dept);
if (m == null) throw new IllegalArgumentException("unknown department " + dept);
return m.get();
}
}

Observer - reacting to hospital events without coupling
public record AppointmentBooked(String patientId, String service, LocalDateTime slot) { }
public interface Listener<E> { void on(E event); }
public final class EventBus<E> {
private final List<Listener<E>> listeners = new CopyOnWriteArrayList<>();
public void subscribe(Listener<E> l) { listeners.add(l); }
public void publish(E e) { for (Listener<E> l : listeners) l.on(e); }
}
public final class SmsReminder
implements Listener<AppointmentBooked> {
public void on(AppointmentBooked e) { /* send SMS reminder */ } }
public final class InvoiceCreator implements Listener<AppointmentBooked> {
public void on(AppointmentBooked e) { /* open a provisional bill */ } }
public final class EhrUpdater
implements Listener<AppointmentBooked> {
public void on(AppointmentBooked e) { /* push to external healthcare (HL7/FHIR) system */ } }
public final class AppointmentService {
// knows nothing about SMS, billing or EHR
private final EventBus<AppointmentBooked> bus;
public AppointmentService(EventBus<AppointmentBooked> bus) { this.bus = bus; }
public Appointment book(Bookable svc, Patient p, LocalDateTime slot) {
Appointment a = svc.book(p, slot);
bus.publish(new AppointmentBooked(p.id(), svc.getClass().getSimpleName(), slot));
return a;
}
}
// Composition root: the only place that knows concrete classes
EventBus<AppointmentBooked> bus = new EventBus<>();
bus.subscribe(new SmsReminder()); bus.subscribe(new InvoiceCreator()); bus.subscribe(new EhrUpdater());
PaymentStrategyFactory pay = new PaymentStrategyFactory(List.of(new CashPayment(), new CardPayment(cardGw), new
InsurancePayment(starHealth)));

Pattern

Coupling removed

Extensibility gained

Strategy

BillingService / CheckoutService no longer know
payment details

New payment method (UPI, wallet) = one class

Factory

Object creation and lookup centralised; no new or if chains
in services

New department / service registered, not coded into
callers

Observer

Booking no longer calls SMS, billing and EHR directly

New reaction (e.g. insurer pre-authorisation) = new
listener

DIP (all)

Policy depends on interfaces; details injected

Unit tests use fakes; vendor change touches only the
adapter

Q5. Original vs redesigned architecture
Quality attribute

Original architecture

Redesigned architecture

Maintainability

God classes and duplicated if chains; a change has
unpredictable reach; low cohesion, high coupling

Single-purpose classes, high cohesion; a change is
localised to the class owning that responsibility (SRP)

Testability

Needs real DB, SMS and payment gateways;
behaviour tied to concrete classes; slow integration
tests only

Collaborators injected as interfaces; lambdas/fakes for
unit tests; contract tests per interface

Extensibility

Closed to extension: each new department, payment
method or integration edits existing classes (OCP
violated)

Open for extension: new implementation + registration;
existing classes unchanged

Regression risk

High - shared code modified for every feature

Low - existing, tested classes untouched

Substitutability

Stubs and UnsupportedOperationException in
fat interfaces

Role interfaces with contracts; any implementation can
replace another

Team scalability

Merge conflicts in the same large classes

Teams own separate modules/adapters

Upfront cost

Low - fast to start

Higher - more types, wiring and discipline (the price of
lower cost of change)

Advanced OOP with Java - M3: The Cost of Change - Case Study Answers

Page 25


Cost of introducing a new hospital service (example: Telemedicine consultation)
Aspect

Original

Redesigned

Classes modified

About 6-8: HospitalManager, billing if chain,
scheduling, report generation, UI mapping, DB script,
notification text

0 existing business classes; wiring line in the
composition root

New classes


