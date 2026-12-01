/*
 * Case Study 1: Smart Navigation System
 * Dependency Inversion, Ports & Adapters, Composition Root, Law of Demeter
 * Advanced OOP with Java - Module M4: Failure as a First-Class Design Concern
 *
 * Compile & run:  javac Main.java && java Main        (Java 17+, tested design targets Java 21)
 */

// =====================================================================
// LEGACY (for reference only): one class owns GPS, SQL, algorithms, SMS
// =====================================================================
class LegacyNavigationManager {
    private Object gpsClient;                       // vendor SDK type leaks in
    private java.sql.Connection dbConn;             // JDBC leaks in
    private String algorithm = "SHORTEST";          // control-coupling flag
    private Object smsGateway;
    private Object lastRoute;

    void connectGps(String vendor) {
        if (vendor.equals("GARMIN")) { /* Garmin SDK calls */ }
        else if (vendor.equals("GOOGLE")) { /* Google SDK calls */ }
    }
    double[] readPosition() { return new double[]{0, 0}; }
    void saveRoute(Object route) { /* INSERT INTO routes ... */ }
    Object loadRoute(String id) { return null; }
    Object calculateRoute(Object[] stops) {
        if (algorithm.equals("SHORTEST")) { /* ... */ }
        else if (algorithm.equals("FASTEST")) { /* ... */ }
        return lastRoute;
    }
    double calculateDistance() { return 0; }
    void notifyDelivery(String phone) { /* smsGateway.send(...) */ }
}

// =====================================================================
// DOMAIN: model, ports, service, algorithms
// =====================================================================
record Coordinate(double lat, double lon) {
    Coordinate {
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180)
            throw new IllegalArgumentException("Invalid coordinate: " + lat + "," + lon);
    }

    /** Haversine distance in km - pure domain logic, no infrastructure. */
    double distanceKmTo(Coordinate o) {
        double r = 6371.0;
        double dLat = Math.toRadians(o.lat - lat), dLon = Math.toRadians(o.lon - lon);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(o.lat))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.sqrt(a));
    }
}

record Waypoint(String name, Coordinate location) {}

record Route(String id, java.util.List<Waypoint> stops, double distanceKm) {
    Route { stops = java.util.List.copyOf(stops); }
}

// Small, role-specific interfaces -> Interface Segregation Principle.
interface GpsPort { Coordinate currentPosition(); }
interface RouteRepository { void save(Route route); java.util.Optional<Route> findById(String id); }
interface DeliveryNotifier { void routeStarted(String driverName, Route route); }
interface RouteAlgorithm { Route plan(String routeId, Coordinate start, java.util.List<Waypoint> stops); }

class NavigationService {
    private final GpsPort gps;
    private final RouteAlgorithm algorithm;
    private final RouteRepository repository;
    private final DeliveryNotifier notifier;

    NavigationService(GpsPort gps, RouteAlgorithm algorithm,
                      RouteRepository repository, DeliveryNotifier notifier) {
        this.gps = gps; this.algorithm = algorithm;
        this.repository = repository; this.notifier = notifier;
    }

    Route startDelivery(String driverName, String routeId, java.util.List<Waypoint> stops) {
        Coordinate here = gps.currentPosition();
        Route route = algorithm.plan(routeId, here, stops);
        repository.save(route);
        notifier.routeStarted(driverName, route);
        return route;
    }
}

class NearestNeighbourAlgorithm implements RouteAlgorithm {
    public Route plan(String id, Coordinate start, java.util.List<Waypoint> stops) {
        java.util.List<Waypoint> left = new java.util.ArrayList<>(stops);
        java.util.List<Waypoint> ordered = new java.util.ArrayList<>();
        Coordinate cur = start; double total = 0;
        while (!left.isEmpty()) {
            Coordinate from = cur;
            Waypoint next = left.stream()
                    .min(java.util.Comparator.comparingDouble(w -> from.distanceKmTo(w.location())))
                    .get();
            total += cur.distanceKmTo(next.location());
            cur = next.location(); ordered.add(next); left.remove(next);
        }
        return new Route(id, ordered, total);
    }
}

class GivenOrderAlgorithm implements RouteAlgorithm { // new algorithm = new class, nothing else changes (OCP)
    public Route plan(String id, Coordinate start, java.util.List<Waypoint> stops) {
        double total = 0; Coordinate cur = start;
        for (Waypoint w : stops) { total += cur.distanceKmTo(w.location()); cur = w.location(); }
        return new Route(id, stops, total);
    }
}

// =====================================================================
// INFRASTRUCTURE adapters
// =====================================================================
/** Adapter for a vendor GPS SDK. Only this class knows the vendor's API. */
class VendorGpsAdapter implements GpsPort {
    /** stand-in for a third-party SDK with its own vocabulary */
    static class VendorSdk { double[] getLatLngArray() { return new double[]{17.3850, 78.4867}; } }

    private final VendorSdk sdk = new VendorSdk();

    public Coordinate currentPosition() {
        double[] p = sdk.getLatLngArray();
        return new Coordinate(p[0], p[1]);
    }
}

class InMemoryRouteRepository implements RouteRepository {
    private final java.util.Map<String, Route> store = new java.util.HashMap<>();
    public void save(Route r) { store.put(r.id(), r); }
    public java.util.Optional<Route> findById(String id) { return java.util.Optional.ofNullable(store.get(id)); }
}

class JdbcRouteRepository implements RouteRepository { // production adapter (SQL omitted)
    private final javax.sql.DataSource ds;
    JdbcRouteRepository(javax.sql.DataSource ds) { this.ds = ds; }
    public void save(Route r) { /* INSERT INTO route(id, distance_km) VALUES (?, ?) */ }
    public java.util.Optional<Route> findById(String id) { return java.util.Optional.empty(); }
}

class ConsoleNotifier implements DeliveryNotifier {
    public void routeStarted(String d, Route r) {
        System.out.printf("[notify] %s started route %s (%.1f km, %d stops)%n",
                d, r.id(), r.distanceKm(), r.stops().size());
    }
}

// =====================================================================
// COMPOSITION ROOT: the only place that knows concrete classes
// =====================================================================
class CompositionRoot {
    static NavigationService production() {
        return new NavigationService(
                new VendorGpsAdapter(),
                new NearestNeighbourAlgorithm(),
                new InMemoryRouteRepository(),   // swap for new JdbcRouteRepository(dataSource)
                new ConsoleNotifier());
    }
}

// =====================================================================
// DELETE-THE-INFRASTRUCTURE CHECK
// Uses ONLY domain types + lambdas. Compiles with the infrastructure deleted.
// =====================================================================
class DeleteInfrastructureCheck {
    static void run() {
        java.util.List<Route> saved = new java.util.ArrayList<>();
        java.util.List<String> messages = new java.util.ArrayList<>();

        GpsPort fakeGps = () -> new Coordinate(0, 0);                 // no GPS hardware
        RouteRepository fakeRepo = new RouteRepository() {            // no database
            public void save(Route r) { saved.add(r); }
            public java.util.Optional<Route> findById(String id) {
                return saved.stream().filter(r -> r.id().equals(id)).findFirst();
            }
        };
        DeliveryNotifier fakeNotifier = (d, r) -> messages.add(d + ":" + r.id());

        NavigationService svc = new NavigationService(
                fakeGps, new NearestNeighbourAlgorithm(), fakeRepo, fakeNotifier);

        Route r = svc.startDelivery("Ravi", "R-1", java.util.List.of(
                new Waypoint("far", new Coordinate(0, 3)),
                new Waypoint("near", new Coordinate(0, 1))));

        check(r.stops().get(0).name().equals("near"), "nearest stop should be first");
        check(saved.size() == 1, "route persisted through the port");
        check(messages.equals(java.util.List.of("Ravi:R-1")), "notification sent through the port");
        check(Math.abs(r.distanceKm() - 333.58) < 0.5, "distance ~ 3 degrees of longitude at equator");
        System.out.println("Delete-the-infrastructure check: PASSED");
    }

    static void check(boolean ok, String msg) { if (!ok) throw new AssertionError(msg); }
}

// =====================================================================
// LAW OF DEMETER: delegation + "tell, don't ask"
// =====================================================================
// BEFORE (train wreck): double lat = driver.getVehicle().getGpsUnit().getLocation().getLatitude();
// Any change to Vehicle, GpsUnit or Location breaks every caller.
class GpsUnit {
    private final GpsPort port;
    GpsUnit(GpsPort port) { this.port = port; }
    Coordinate position() { return port.currentPosition(); }
}

class Vehicle {
    private final GpsUnit gpsUnit;
    Vehicle(GpsUnit gpsUnit) { this.gpsUnit = gpsUnit; }
    Coordinate position() { return gpsUnit.position(); }   // delegate, do not expose gpsUnit
}

class Driver {
    private final String name; private final Vehicle vehicle;
    Driver(String name, Vehicle vehicle) { this.name = name; this.vehicle = vehicle; }
    String name() { return name; }
    Coordinate position() { return vehicle.position(); }   // talks only to its direct friend

    /** "Tell, don't ask": behaviour lives where the data is. */
    double distanceKmTo(Waypoint stop) { return position().distanceKmTo(stop.location()); }
}

class DeliveryDispatcher {
    String closerStop(Driver driver, Waypoint a, Waypoint b) {   // one dot per collaborator
        return driver.distanceKmTo(a) <= driver.distanceKmTo(b) ? a.name() : b.name();
    }
}

// =====================================================================
// MAIN
// =====================================================================
class Main {
    public static void main(String[] args) {
        NavigationService svc = CompositionRoot.production();
        svc.startDelivery("Asha", "R-100", java.util.List.of(
                new Waypoint("Charminar", new Coordinate(17.3616, 78.4747)),
                new Waypoint("HITEC City", new Coordinate(17.4435, 78.3772)),
                new Waypoint("Secunderabad", new Coordinate(17.4399, 78.4983))));

        DeleteInfrastructureCheck.run();

        Driver d = new Driver("Ravi", new Vehicle(new GpsUnit(() -> new Coordinate(0, 0))));
        System.out.println("Closer stop: " + new DeliveryDispatcher().closerStop(d,
                new Waypoint("A", new Coordinate(0, 5)), new Waypoint("B", new Coordinate(0, 2))));
    }
}
