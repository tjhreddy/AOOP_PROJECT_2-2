/*
 * Case Study 4: Smart Elevator Management System
 * State Machines, Events and Functional Programming
 * Advanced OOP with Java - Module M4: Failure as a First-Class Design Concern
 *
 * Patterns: sealed State machine, Strategy, Template Method, Observer (event bus),
 *           Command, Chain of Responsibility, functional interfaces, Streams
 *
 * Compile & run:  javac Main.java && java Main        (Java 21 required: sealed types + pattern-matching switch)
 */

// =====================================================================
// Q1: LEGACY - Boolean flags (for reference only)
// =====================================================================
class LegacyElevator {
    boolean isMoving, isDoorOpen, isEmergency, isMaintenanceMode;
    void openDoor() { isDoorOpen = true; }      // nothing stops this while moving
    void move(int f) { isMoving = true; }       // forgot to check isDoorOpen / isEmergency
    void emergency() { isEmergency = true; }    // forgot to clear isMoving
}

// =====================================================================
// Q2: SEALED STATES, EVENTS AND THE TRANSITION FUNCTION
// =====================================================================
sealed interface State permits Idle, Moving, DoorsOpen, EmergencyStopped, EmergencyEvacuation,
        Maintenance, MaintenanceDoorsOpen, MaintenanceMoving {}
record Idle() implements State {}
record Moving(int target) implements State {}
record DoorsOpen() implements State {}
record EmergencyStopped() implements State {}
record EmergencyEvacuation() implements State {}   // stopped, doors open so people can leave
record Maintenance() implements State {}
record MaintenanceDoorsOpen() implements State {}
record MaintenanceMoving(int target) implements State {}   // slow inspection run

sealed interface Event permits Dispatch, Arrive, OpenDoor, CloseDoor, EmergencyStop,
        ResetEmergency, EnterMaintenance, ExitMaintenance {}
record Dispatch(int floor) implements Event {}
record Arrive() implements Event {}
record OpenDoor() implements Event {}
record CloseDoor() implements Event {}
record EmergencyStop() implements Event {}
record ResetEmergency() implements Event {}
record EnterMaintenance() implements Event {}
record ExitMaintenance() implements Event {}

class IllegalTransitionException extends IllegalStateException {
    IllegalTransitionException(State s, Event e) {
        super(s.getClass().getSimpleName() + " cannot handle " + e.getClass().getSimpleName());
    }
}

final class ElevatorMachine {
    /** Outer switch is exhaustive over the sealed State type: adding a state is a compile error until handled. */
    static State next(State s, Event e) {
        return switch (s) {
            case Idle i -> switch (e) {
                case Dispatch d -> new Moving(d.floor());
                case OpenDoor o -> new DoorsOpen();
                case EmergencyStop x -> new EmergencyStopped();
                case EnterMaintenance m -> new Maintenance();
                default -> reject(s, e);
            };
            case Moving m -> switch (e) {
                case Arrive a -> new Idle();
                case EmergencyStop x -> new EmergencyStopped();
                default -> reject(s, e);
            };
            case DoorsOpen d -> switch (e) {
                case CloseDoor c -> new Idle();
                case EmergencyStop x -> new EmergencyEvacuation();
                case EnterMaintenance m -> new MaintenanceDoorsOpen();
                default -> reject(s, e);
            };
            case EmergencyStopped es -> switch (e) {
                case OpenDoor o -> new EmergencyEvacuation();
                case ResetEmergency r -> new Idle();
                default -> reject(s, e);
            };
            case EmergencyEvacuation ev -> switch (e) {
                case CloseDoor c -> new EmergencyStopped();
                case ResetEmergency r -> new DoorsOpen();
                default -> reject(s, e);
            };
            case Maintenance mt -> switch (e) {
                case Dispatch d -> new MaintenanceMoving(d.floor());
                case OpenDoor o -> new MaintenanceDoorsOpen();
                case ExitMaintenance x -> new Idle();
                default -> reject(s, e);
            };
            case MaintenanceDoorsOpen md -> switch (e) {
                case CloseDoor c -> new Maintenance();
                case ExitMaintenance x -> new DoorsOpen();
                default -> reject(s, e);
            };
            case MaintenanceMoving mm -> switch (e) {
                case Arrive a -> new Maintenance();
                case EmergencyStop x -> new Maintenance();   // stops the inspection run
                default -> reject(s, e);
            };
        };
    }

    private static State reject(State s, Event e) { throw new IllegalTransitionException(s, e); }
}

/** Flag analysis: order M (moving) D (door open) E (emergency) T (maintenance). */
final class FlagAnalysis {
    static boolean valid(boolean m, boolean d, boolean e, boolean t) {
        if (m && d) return false;   // never move with the doors open
        if (m && e) return false;   // emergency means the car is stopped
        if (e && t) return false;   // emergency and maintenance are mutually exclusive
        return true;
    }

    static String flagsOf(State s) {
        return switch (s) {
            case Idle i -> "0000";                 case Moving m -> "1000";
            case DoorsOpen d -> "0100";            case EmergencyStopped x -> "0010";
            case EmergencyEvacuation v -> "0110";  case Maintenance t -> "0001";
            case MaintenanceDoorsOpen u -> "0101"; case MaintenanceMoving w -> "1001";
        };
    }

    static void print(State[] states) {
        int validCount = 0;
        for (int b = 0; b < 16; b++)
            if (valid((b & 8) != 0, (b & 4) != 0, (b & 2) != 0, (b & 1) != 0)) validCount++;
        System.out.println("flag combinations=" + 16 + " valid=" + validCount + " invalid=" + (16 - validCount));
        boolean allMap = true;
        for (State s : states) {
            String f = flagsOf(s);
            allMap &= valid(f.charAt(0) == '1', f.charAt(1) == '1', f.charAt(2) == '1', f.charAt(3) == '1');
        }
        System.out.println("every state maps to a valid flag pattern: " + allMap);
    }
}

// =====================================================================
// Q3: OBSERVER - typed events and the event bus
// =====================================================================
/** Event ownership: immutable records defined by the elevator domain; only Elevator publishes them. */
sealed interface ElevatorEvent permits FloorRequested, EmergencyRaised, ArrivedAtFloor {
    int elevatorId(); long sequence();
}
record FloorRequested(int elevatorId, long sequence, int floor) implements ElevatorEvent {}
record EmergencyRaised(int elevatorId, long sequence, String reason) implements ElevatorEvent {}
record ArrivedAtFloor(int elevatorId, long sequence, int floor) implements ElevatorEvent {}

/** Subscriber lifecycle: subscribe() hands back a handle; close() unsubscribes. */
interface Subscription extends AutoCloseable { @Override void close(); }

class ElevatorEventBus {
    private record Sub(Class<? extends ElevatorEvent> type, java.util.function.Consumer<ElevatorEvent> handler) {}

    private final java.util.List<Sub> subs = new java.util.concurrent.CopyOnWriteArrayList<>(); // safe to unsubscribe mid-dispatch
    private final java.util.Deque<ElevatorEvent> queue = new java.util.ArrayDeque<>();
    private final java.util.concurrent.atomic.AtomicLong seq = new java.util.concurrent.atomic.AtomicLong();
    final java.util.List<String> deadLetters = new java.util.ArrayList<>();
    private boolean dispatching = false;

    long nextSequence() { return seq.incrementAndGet(); }

    <T extends ElevatorEvent> Subscription subscribe(Class<T> type, java.util.function.Consumer<? super T> handler) {
        Sub s = new Sub(type, e -> handler.accept(type.cast(e)));
        subs.add(s);
        return () -> subs.remove(s);
    }

    /** Ordering: FIFO. A publish made from inside a handler is queued, never delivered re-entrantly.
     *  Delivery: in-process, at-most-once; a failing subscriber is isolated and recorded as a dead letter. */
    synchronized void publish(ElevatorEvent e) {
        queue.add(e);
        if (dispatching) return;
        dispatching = true;
        try {
            while (!queue.isEmpty()) {
                ElevatorEvent next = queue.poll();
                for (Sub s : subs) {
                    if (!s.type().isInstance(next)) continue;
                    try { s.handler().accept(next); }
                    catch (RuntimeException ex) {
                        deadLetters.add(next.getClass().getSimpleName() + "#" + next.sequence() + ": " + ex.getMessage());
                    }
                }
            }
        } finally { dispatching = false; }
    }
}

// =====================================================================
// Q2 (cont.): ELEVATOR CONTEXT, STRATEGY, TEMPLATE METHOD
// =====================================================================
class Elevator {
    final int id;
    private State state = new Idle();
    private int floor = 0;
    private final java.util.List<Integer> pending = new java.util.ArrayList<>();
    final java.util.List<String> log = new java.util.ArrayList<>();
    private final ElevatorEventBus bus;

    Elevator(int id, ElevatorEventBus bus) { this.id = id; this.bus = bus; }

    State state() { return state; }
    int floor() { return floor; }
    java.util.List<Integer> pending() { return pending; }

    boolean inMaintenance() {
        return state instanceof Maintenance || state instanceof MaintenanceDoorsOpen || state instanceof MaintenanceMoving;
    }

    void handle(Event e) {
        State before = state;
        state = ElevatorMachine.next(state, e);   // throws on an illegal transition, state unchanged
        if (e instanceof Arrive) {
            if (before instanceof Moving m) floor = m.target();
            else if (before instanceof MaintenanceMoving mm) floor = mm.target();
            bus.publish(new ArrivedAtFloor(id, bus.nextSequence(), floor));
        }
        if (e instanceof EmergencyStop) bus.publish(new EmergencyRaised(id, bus.nextSequence(), "emergency stop pressed"));
        log.add(before.getClass().getSimpleName() + " --" + e.getClass().getSimpleName() + "--> " + state.getClass().getSimpleName());
    }

    void enqueue(int target) {
        pending.add(target);
        bus.publish(new FloorRequested(id, bus.nextSequence(), target));
    }

    /** Serve one pending request using whatever scheduling strategy is passed in. */
    boolean runNext(FloorSelector selector) {
        if (!(state instanceof Idle)) return false;
        java.util.OptionalInt target = selector.pick(floor, pending);
        if (target.isEmpty()) return false;
        pending.remove(Integer.valueOf(target.getAsInt()));
        handle(new Dispatch(target.getAsInt())); handle(new Arrive());
        handle(new OpenDoor()); handle(new CloseDoor());
        return true;
    }
}

/** Strategy: one small interface per variation axis (scheduling). A functional interface, so lambdas work. */
@FunctionalInterface
interface FloorSelector { java.util.OptionalInt pick(int currentFloor, java.util.List<Integer> pending); }

final class Selectors {
    static final FloorSelector FIFO = (cur, p) ->
            p.isEmpty() ? java.util.OptionalInt.empty() : java.util.OptionalInt.of(p.get(0));

    static final FloorSelector NEAREST = (cur, p) ->
            p.stream().min(java.util.Comparator.comparingInt(f -> Math.abs(f - cur)))
                    .map(java.util.OptionalInt::of).orElseGet(java.util.OptionalInt::empty);

    // A new strategy is one expression, e.g.:
    static final FloorSelector HIGHEST_FIRST = (cur, p) ->
            p.stream().max(Integer::compare).map(java.util.OptionalInt::of).orElseGet(java.util.OptionalInt::empty);
}

/** Template Method: fixed trip procedure, subclass overrides the varying steps (one axis only). */
abstract class TripProcedure {
    final java.util.List<String> run(int from, int to) {
        java.util.List<String> steps = new java.util.ArrayList<>();
        steps.add("safety check");
        if (closeDoorsFirst()) steps.add("close doors");
        steps.add("move " + from + "->" + to + " at " + speed() + " m/s");
        if (openDoorsOnArrival()) steps.add("open doors");
        return steps;
    }
    protected abstract double speed();
    protected boolean closeDoorsFirst() { return true; }
    protected boolean openDoorsOnArrival() { return true; }
}
class PassengerTrip extends TripProcedure { protected double speed() { return 1.6; } }
class InspectionTrip extends TripProcedure {
    protected double speed() { return 0.3; }
    protected boolean openDoorsOnArrival() { return false; }
}

// =====================================================================
// Q4: COMMAND, CHAIN OF RESPONSIBILITY, FUNCTIONAL INTERFACES
// =====================================================================
record Request(int elevatorId, int floor, boolean emergency) {}

/** Command: a request becomes an object that can be queued, logged and executed later. */
@FunctionalInterface interface ElevatorCommand { void execute(Elevator e); }

/** Chain of Responsibility built from lambdas: each handler either produces a command or passes. */
@FunctionalInterface
interface RequestHandler {
    java.util.Optional<ElevatorCommand> handle(Request r, Elevator e);
    default RequestHandler orElse(RequestHandler next) {
        return (r, e) -> { var c = handle(r, e); return c.isPresent() ? c : next.handle(r, e); };
    }
}

final class RequestPipeline {
    // Predicate<T>: reusable yes/no rules
    static final java.util.function.Predicate<Request> IS_EMERGENCY = Request::emergency;
    static final java.util.function.Predicate<Request> VALID_FLOOR = r -> r.floor() >= 0 && r.floor() <= 20;

    // Function<A,B>: transforms a request into a command
    static final java.util.function.Function<Request, ElevatorCommand> TO_COMMAND = r -> el -> el.enqueue(r.floor());

    private static java.util.Optional<ElevatorCommand> cmd(ElevatorCommand c) { return java.util.Optional.of(c); }

    static final RequestHandler EMERGENCY = (r, e) ->
            IS_EMERGENCY.test(r) ? cmd(el -> el.handle(new EmergencyStop())) : java.util.Optional.empty();
    static final RequestHandler BAD_FLOOR = (r, e) ->
            !VALID_FLOOR.test(r) ? cmd(el -> el.log.add("REJECT floor " + r.floor() + " (out of range)")) : java.util.Optional.empty();
    static final RequestHandler LOCKOUT = (r, e) ->
            e.inMaintenance() ? cmd(el -> el.log.add("REJECT floor " + r.floor() + " (car in maintenance)")) : java.util.Optional.empty();
    static final RequestHandler NORMAL = (r, e) -> cmd(TO_COMMAND.apply(r));

    static final RequestHandler CHAIN = EMERGENCY.orElse(BAD_FLOOR).orElse(LOCKOUT).orElse(NORMAL);
}

class RequestProcessor {
    private final RequestHandler chain;
    private final java.util.Deque<ElevatorCommand> queue = new java.util.ArrayDeque<>();
    private final java.util.function.Consumer<String> audit;   // Consumer<T>: a sink with no result

    RequestProcessor(RequestHandler chain, java.util.function.Consumer<String> audit) { this.chain = chain; this.audit = audit; }

    void submit(Request r, Elevator e) {
        chain.handle(r, e).ifPresent(c -> { queue.add(c); audit.accept("queued request floor " + r.floor()); });
    }
    void drain(Elevator e) { while (!queue.isEmpty()) queue.poll().execute(e); }
}

// =====================================================================
// Q5: STREAMS AND parallelStream() CONCERNS
// =====================================================================
class StreamDemos {
    static void run() {
        java.util.List<Request> requests = java.util.List.of(
                new Request(1, 5, false), new Request(1, 3, false), new Request(2, 9, false),
                new Request(1, 12, false), new Request(2, 7, true), new Request(1, 3, false));

        java.util.List<Integer> floors = requests.stream()
                .filter(r -> r.elevatorId() == 1)
                .filter(java.util.function.Predicate.not(Request::emergency))
                .map(Request::floor).distinct().sorted().toList();
        System.out.println("car 1 floors (distinct, sorted): " + floors);

        System.out.println("requests per car: " + requests.stream().collect(
                java.util.stream.Collectors.groupingBy(Request::elevatorId, java.util.TreeMap::new,
                        java.util.stream.Collectors.counting())));

        // Laziness: nothing runs until a terminal operation; findFirst short-circuits.
        java.util.List<String> trace = new java.util.ArrayList<>();
        java.util.stream.Stream<Integer> lazy = java.util.List.of(5, 3, 9, 1, 7).stream()
                .peek(f -> trace.add("saw " + f)).filter(f -> f > 4).map(f -> f * 10);
        System.out.println("pipeline built, trace entries = " + trace.size());
        System.out.println("findFirst = " + lazy.findFirst().get() + ", trace = " + trace);

        // Single use
        java.util.stream.Stream<Integer> once = java.util.stream.Stream.of(1, 2, 3);
        once.count();
        try { once.count(); } catch (IllegalStateException ex) { System.out.println("second use -> " + ex.getMessage()); }

        // Parallel: shared mutable state is a data race, not just 'slower'.
        // A dedicated 8-thread pool forces real parallelism regardless of the machine's core count.
        int[] unsafe = {0};
        java.util.concurrent.ForkJoinPool pool = new java.util.concurrent.ForkJoinPool(8);
        try {
            pool.submit(() -> java.util.stream.IntStream.range(0, 100_000).parallel().forEach(i -> {
                int v = unsafe[0]; Thread.yield(); unsafe[0] = v + 1;   // non-atomic read-modify-write, window widened
            })).get();
        } catch (Exception ex) { throw new RuntimeException(ex); }
        finally { pool.shutdown(); }
        long safe = java.util.stream.IntStream.range(0, 100_000).parallel().mapToLong(i -> 1L).sum();
        System.out.println("unsafe shared counter = " + unsafe[0] + " (expected 100000, varies per run)");
        System.out.println("reduction-based count = " + safe + " (always 100000)");
        System.out.println("parallel + toList keeps encounter order: "
                + java.util.stream.IntStream.rangeClosed(1, 8).parallel().boxed().toList());
    }
}

// =====================================================================
// MAIN - complete runnable program
// =====================================================================
class Main {
    static String name(Object o) { return o.getClass().getSimpleName(); }

    public static void main(String[] args) {
        State[] states = { new Idle(), new Moving(1), new DoorsOpen(), new EmergencyStopped(), new EmergencyEvacuation(),
                new Maintenance(), new MaintenanceDoorsOpen(), new MaintenanceMoving(1) };
        Event[] events = { new Dispatch(1), new Arrive(), new OpenDoor(), new CloseDoor(), new EmergencyStop(),
                new ResetEmergency(), new EnterMaintenance(), new ExitMaintenance() };

        System.out.println("-- Flags");
        FlagAnalysis.print(states);
        int legal = 0;
        for (State s : states) for (Event e : events) {
            String result;
            try { result = name(ElevatorMachine.next(s, e)); legal++; } catch (IllegalTransitionException ex) { result = "-"; }
            System.out.println("T|" + name(s) + "|" + name(e) + "|" + result);
        }
        System.out.println("legal transitions = " + legal + " of " + states.length * events.length);

        System.out.println("-- Observer, Command, Chain of Responsibility");
        ElevatorEventBus bus = new ElevatorEventBus();
        bus.subscribe(FloorRequested.class, e -> System.out.println("  [display] request floor " + e.floor() + " (seq " + e.sequence() + ")"));
        Subscription arrivals = bus.subscribe(ArrivedAtFloor.class, e -> System.out.println("  [display] arrived at " + e.floor()));
        bus.subscribe(EmergencyRaised.class, e -> { throw new RuntimeException("SMS gateway down"); });
        bus.subscribe(EmergencyRaised.class, e -> System.out.println("  [security] EMERGENCY in car " + e.elevatorId()));

        Elevator car = new Elevator(1, bus);
        RequestProcessor proc = new RequestProcessor(RequestPipeline.CHAIN, msg -> System.out.println("  audit: " + msg));
        proc.submit(new Request(1, 9, false), car);
        proc.submit(new Request(1, 4, false), car);
        proc.submit(new Request(1, 25, false), car);   // rejected by BAD_FLOOR
        proc.drain(car);
        System.out.println("pending after drain = " + car.pending());

        java.util.function.BooleanSupplier rushHour = () -> true;   // Supplier flavour
        java.util.function.Supplier<FloorSelector> policy = () -> rushHour.getAsBoolean() ? Selectors.NEAREST : Selectors.FIFO;
        while (car.runNext(policy.get())) { }   // serve until empty

        arrivals.close();                                    // unsubscribe the arrival display
        car.enqueue(2); car.runNext(Selectors.FIFO);         // request still shown, arrival no longer
        proc.submit(new Request(1, -1, true), car); proc.drain(car);   // emergency
        try { car.handle(new Dispatch(9)); } catch (IllegalTransitionException ex) { System.out.println("blocked: " + ex.getMessage()); }
        car.handle(new ResetEmergency());
        car.handle(new EnterMaintenance());                  // car is Idle -> Maintenance
        proc.submit(new Request(1, 6, false), car); proc.drain(car);   // locked out
        System.out.println("dead letters: " + bus.deadLetters);
        System.out.println("elevator log:");
        car.log.forEach(l -> System.out.println("  " + l));

        System.out.println("-- Strategy and Template Method");
        System.out.println("FIFO from 3 with [9,4,1] -> " + Selectors.FIFO.pick(3, java.util.List.of(9, 4, 1)));
        System.out.println("NEAREST from 3 with [9,4,1] -> " + Selectors.NEAREST.pick(3, java.util.List.of(9, 4, 1)));
        System.out.println("passenger : " + new PassengerTrip().run(0, 7));
        System.out.println("inspection: " + new InspectionTrip().run(0, 7));

        System.out.println("-- Streams");
        StreamDemos.run();
    }
}
