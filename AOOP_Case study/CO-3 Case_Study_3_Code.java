/*
 * Case Study 3: Banking Application
 * Structural and Behavioural Design Patterns
 * Advanced OOP with Java - Module M4: Failure as a First-Class Design Concern
 *
 * Patterns: Adapter, Decorator, Proxy, Facade, Composite, Flyweight, Bridge,
 *           State machine, Chain of Responsibility, Observer, Command, Template Method
 *
 * Compile & run:  javac Main.java && java Main        (Java 21 required: pattern/switch features)
 */

// =====================================================================
// Q1: DOMAIN VOCABULARY, PORT AND ADAPTERS
// =====================================================================
record PaymentRequest(String requester, String account, java.math.BigDecimal amount, String cardToken) {}

record PaymentResult(boolean success, String reference, String message) {
    static PaymentResult ok(String ref) { return new PaymentResult(true, ref, "OK"); }
    static PaymentResult failed(String msg) { return new PaymentResult(false, null, msg); }
}

class TransientGatewayException extends RuntimeException {   // retryable failure, in OUR vocabulary
    TransientGatewayException(String m) { super(m); }
}

/** Port: the only payment API the application knows. */
interface PaymentGateway { PaymentResult charge(PaymentRequest request); }

/** Third-party SDK #1: cents + currency, returns a Map. (Stand-in for a vendor jar.) */
class StripeLikeSdk {
    java.util.Map<String, Object> createCharge(long cents, String currency, String token) {
        return java.util.Map.of("id", "ch_" + cents, "status", token.isEmpty() ? "failed" : "succeeded");
    }
}

/** Third-party SDK #2: decimal string, returns an int code. */
class PayuLikeSdk {
    private String lastId = "";
    int makePayment(String amount, String card) { lastId = "pu_" + amount; return card.isEmpty() ? 7 : 0; }
    String lastTransactionId() { return lastId; }
}

class StripeLikeAdapter implements PaymentGateway {
    private final StripeLikeSdk sdk = new StripeLikeSdk();
    public PaymentResult charge(PaymentRequest r) {
        long cents = r.amount().movePointRight(2).longValueExact();   // domain amount -> vendor cents
        var resp = sdk.createCharge(cents, "INR", r.cardToken());
        return "succeeded".equals(resp.get("status"))
                ? PaymentResult.ok((String) resp.get("id")) : PaymentResult.failed("declined by gateway A");
    }
}

class PayuLikeAdapter implements PaymentGateway {
    private final PayuLikeSdk sdk = new PayuLikeSdk();
    public PaymentResult charge(PaymentRequest r) {
        int code = sdk.makePayment(r.amount().toPlainString(), r.cardToken());   // domain amount -> vendor string
        return code == 0 ? PaymentResult.ok(sdk.lastTransactionId())
                : PaymentResult.failed("declined by gateway B (code " + code + ")");
    }
}

/** Test double that fails transiently n times - used to show retry behaviour. */
class FlakyGateway implements PaymentGateway {
    private int failuresLeft; int calls = 0;
    FlakyGateway(int failures) { this.failuresLeft = failures; }
    public PaymentResult charge(PaymentRequest r) {
        calls++;
        if (failuresLeft-- > 0) throw new TransientGatewayException("timeout");
        return PaymentResult.ok("flaky-ok");
    }
}

// =====================================================================
// Q2: DECORATOR STACK, PROXY, FACADE
// =====================================================================
interface TransactionProcessor { PaymentResult process(PaymentRequest request); }

class GatewayProcessor implements TransactionProcessor {   // the real subject
    private final PaymentGateway gateway;
    GatewayProcessor(PaymentGateway gateway) { this.gateway = gateway; }
    public PaymentResult process(PaymentRequest r) { return gateway.charge(r); }
}

abstract class ProcessorDecorator implements TransactionProcessor {   // same interface, wraps another
    protected final TransactionProcessor next;
    ProcessorDecorator(TransactionProcessor next) { this.next = next; }
}

class ValidationDecorator extends ProcessorDecorator {   // security validation
    ValidationDecorator(TransactionProcessor n) { super(n); }
    public PaymentResult process(PaymentRequest r) {
        if (r.amount().signum() <= 0) return PaymentResult.failed("invalid amount");
        if (r.cardToken() == null) return PaymentResult.failed("missing card token");
        return next.process(r);
    }
}

class RetryDecorator extends ProcessorDecorator {
    private final int maxAttempts;
    RetryDecorator(TransactionProcessor n, int maxAttempts) { super(n); this.maxAttempts = maxAttempts; }
    public PaymentResult process(PaymentRequest r) {
        TransientGatewayException last = null;
        for (int i = 1; i <= maxAttempts; i++) {
            try { return next.process(r); } catch (TransientGatewayException e) { last = e; }
        }
        return PaymentResult.failed("gave up after " + maxAttempts + " attempts: " + last.getMessage());
    }
}

class LoggingDecorator extends ProcessorDecorator {
    private final java.util.List<String> log; private final String label;
    LoggingDecorator(TransactionProcessor n, java.util.List<String> log, String label) {
        super(n); this.log = log; this.label = label;
    }
    public PaymentResult process(PaymentRequest r) {
        log.add(label + " >> " + r.amount());
        try {
            PaymentResult res = next.process(r);
            log.add(label + " << " + (res.success() ? "OK" : res.message()));
            return res;
        } catch (RuntimeException e) { log.add(label + " !! " + e.getMessage()); throw e; }
    }
}

/** Protection Proxy: same interface, controls ACCESS to the real processor. */
class AccessControlProxy implements TransactionProcessor {
    private final TransactionProcessor real; private final java.util.Set<String> allowed;
    AccessControlProxy(TransactionProcessor real, java.util.Set<String> allowed) { this.real = real; this.allowed = allowed; }
    public PaymentResult process(PaymentRequest r) {
        if (!allowed.contains(r.requester())) return PaymentResult.failed("access denied for " + r.requester());
        return real.process(r);
    }
}

/** Facade: a DIFFERENT, simpler interface over several collaborators. */
class BankingFacade {
    private final TransactionProcessor processor;
    BankingFacade(TransactionProcessor processor) { this.processor = processor; }
    String payBill(String user, String account, double amount) {   // one call hides request building + processing
        PaymentResult r = processor.process(new PaymentRequest(user, account, java.math.BigDecimal.valueOf(amount), "tok"));
        return r.success() ? "paid, ref " + r.reference() : "failed: " + r.message();
    }
}

// =====================================================================
// Q3: COMPOSITE, FLYWEIGHT, BRIDGE
// =====================================================================
/** Flyweight: immutable shared state (interest rate, fee) held once per account type. */
record AccountType(String code, double interestRate, int monthlyFee) {
    private static final java.util.Map<String, AccountType> CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    static AccountType of(String code) {
        return CACHE.computeIfAbsent(code, c -> switch (c) {
            case "SAVINGS" -> new AccountType(c, 0.035, 0);
            case "CURRENT" -> new AccountType(c, 0.000, 25);
            default -> throw new IllegalArgumentException("unknown type " + c);
        });
    }
    static int cacheSize() { return CACHE.size(); }
}

interface AccountComponent { String name(); java.math.BigDecimal balance(); }

class Account implements AccountComponent {   // Leaf: extrinsic state only
    private final String name; private final AccountType type; private java.math.BigDecimal balance;
    Account(String name, String typeCode, double opening) {
        this.name = name; this.type = AccountType.of(typeCode); this.balance = java.math.BigDecimal.valueOf(opening);
    }
    public String name() { return name; }
    public java.math.BigDecimal balance() { return balance; }
    AccountType type() { return type; }
    void credit(java.math.BigDecimal a) { balance = balance.add(a); }
    void debit(java.math.BigDecimal a) {
        if (balance.compareTo(a) < 0) throw new IllegalStateException("insufficient funds in " + name);
        balance = balance.subtract(a);
    }
}

class AccountGroup implements AccountComponent {   // Composite: children only here (safe design)
    private final String name; private final java.util.List<AccountComponent> children = new java.util.ArrayList<>();
    AccountGroup(String name) { this.name = name; }
    AccountGroup add(AccountComponent c) { children.add(c); return this; }
    public String name() { return name; }
    public java.math.BigDecimal balance() {
        return children.stream().map(AccountComponent::balance).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
    }
}

/** Bridge: Alert (abstraction) x Channel (implementor) vary independently. */
interface Channel { String deliver(String to, String text); }
class SmsChannel implements Channel { public String deliver(String to, String t) { return "SMS to " + to + ": " + t; } }
class EmailChannel implements Channel { public String deliver(String to, String t) { return "EMAIL to " + to + ": " + t; } }
class PushChannel implements Channel { public String deliver(String to, String t) { return "PUSH to " + to + ": " + t; } }

abstract class Alert {
    protected final Channel channel;
    Alert(Channel channel) { this.channel = channel; }
    abstract String send(String customer);
}
class TransactionAlert extends Alert {
    private final java.math.BigDecimal amount;
    TransactionAlert(Channel c, java.math.BigDecimal amount) { super(c); this.amount = amount; }
    String send(String customer) { return channel.deliver(customer, "Debit of " + amount); }
}
class FraudAlert extends Alert {
    FraudAlert(Channel c) { super(c); }
    String send(String customer) { return channel.deliver(customer, "Suspicious activity - call us"); }
}

// =====================================================================
// Q4: BOOLEAN FLAGS vs EXPLICIT STATE MACHINE
// =====================================================================
/** Legacy flag encoding order: V(validated) A(authorized) C(captured) F(failed) R(reversed). */
class FlagAnalysis {
    static final java.util.Set<String> VALID = java.util.Set.of(
            "00000",   // NEW
            "10000",   // VALIDATED
            "11000",   // AUTHORIZED
            "11100",   // CAPTURED
            "00010",   // FAILED at validation
            "10010",   // FAILED at authorization
            "11010",   // FAILED at capture
            "11101");  // REVERSED (captured, then reversed)

    static void print() {
        int valid = 0;
        for (int m = 0; m < 32; m++) {
            String bits = String.format("%5s", Integer.toBinaryString(m)).replace(' ', '0');
            if (VALID.contains(bits)) valid++;
        }
        System.out.println("combinations=" + (1 << 5) + " valid=" + valid + " invalid=" + (32 - valid));
    }
}

enum TxEvent { VALIDATE, AUTHORIZE, CAPTURE, FAIL, REVERSE }

enum TxState {
    NEW, VALIDATED, AUTHORIZED, CAPTURED, FAILED, REVERSED;

    TxState on(TxEvent e) {   // the whole transition table, compiler-checked
        return switch (this) {
            case NEW        -> switch (e) { case VALIDATE  -> VALIDATED;  case FAIL -> FAILED; default -> illegal(e); };
            case VALIDATED  -> switch (e) { case AUTHORIZE -> AUTHORIZED; case FAIL -> FAILED; default -> illegal(e); };
            case AUTHORIZED -> switch (e) { case CAPTURE   -> CAPTURED;   case FAIL -> FAILED; default -> illegal(e); };
            case CAPTURED   -> switch (e) { case REVERSE   -> REVERSED;   default -> illegal(e); };
            case FAILED, REVERSED -> illegal(e);   // terminal states
        };
    }
    private TxState illegal(TxEvent e) { throw new IllegalStateException(this + " cannot handle " + e); }
}

// =====================================================================
// Q5: BEHAVIOURAL PATTERNS
// =====================================================================
/** Chain of Responsibility: ordered, independent validation rules. */
abstract class ValidationHandler {
    private ValidationHandler next;
    ValidationHandler linkWith(ValidationHandler n) { this.next = n; return n; }
    final java.util.Optional<String> check(PaymentRequest r) {
        java.util.Optional<String> err = verify(r);
        return (err.isPresent() || next == null) ? err : next.check(r);
    }
    protected abstract java.util.Optional<String> verify(PaymentRequest r);
}

class AmountLimitHandler extends ValidationHandler {
    private final java.math.BigDecimal max;
    AmountLimitHandler(java.math.BigDecimal max) { this.max = max; }
    protected java.util.Optional<String> verify(PaymentRequest r) {
        return r.amount().compareTo(max) > 0 ? java.util.Optional.of("amount over limit") : java.util.Optional.empty();
    }
}

class BlockedAccountHandler extends ValidationHandler {
    private final java.util.Set<String> blocked;
    BlockedAccountHandler(java.util.Set<String> blocked) { this.blocked = blocked; }
    protected java.util.Optional<String> verify(PaymentRequest r) {
        return blocked.contains(r.account()) ? java.util.Optional.of("account blocked") : java.util.Optional.empty();
    }
}

/** Observer: one event, many independent subscribers; a failing subscriber cannot block the others. */
record TransactionEvent(String txId, TxState state, java.math.BigDecimal amount) {}
interface TransactionListener { void onEvent(TransactionEvent e); }

class TransactionPublisher {
    private final java.util.List<TransactionListener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    void subscribe(TransactionListener l) { listeners.add(l); }
    void unsubscribe(TransactionListener l) { listeners.remove(l); }
    void publish(TransactionEvent e) {
        for (TransactionListener l : listeners) {
            try { l.onEvent(e); } catch (RuntimeException ex) { System.out.println("listener failed: " + ex.getMessage()); }
        }
    }
}

/** Command: every operation is an object, so it can be logged, replayed and undone. */
interface TxCommand { String describe(); void execute(); void undo(); }

class TransferCommand implements TxCommand {
    private final Account from, to; private final java.math.BigDecimal amount;
    TransferCommand(Account from, Account to, java.math.BigDecimal amount) {
        this.from = from; this.to = to; this.amount = amount;
    }
    public String describe() { return "TRANSFER " + amount + " " + from.name() + " -> " + to.name(); }
    public void execute() { from.debit(amount); to.credit(amount); }
    public void undo() { to.debit(amount); from.credit(amount); }
}

class AuditedExecutor {
    final java.util.List<String> auditLog = new java.util.ArrayList<>();
    private final java.util.Deque<TxCommand> done = new java.util.ArrayDeque<>();

    void run(TxCommand c) {
        try { c.execute(); done.push(c); auditLog.add("#" + (auditLog.size() + 1) + " OK " + c.describe()); }
        catch (RuntimeException e) {
            auditLog.add("#" + (auditLog.size() + 1) + " FAIL " + c.describe() + " (" + e.getMessage() + ")");
        }
    }
    void undoLast() {
        TxCommand c = done.pop(); c.undo();
        auditLog.add("#" + (auditLog.size() + 1) + " UNDO " + c.describe());
    }
}

/** Template Method: fixed dispute workflow, variable steps per dispute type. */
abstract class DisputeProcess {
    final String resolve(String id) {   // the invariant skeleton
        StringBuilder sb = new StringBuilder("dispute " + id + ": acknowledged");
        String evidence = collectEvidence();
        boolean refund = decide(evidence);
        sb.append(" -> evidence[").append(evidence).append("] -> ").append(refund ? "REFUND" : "REJECT");
        return sb.append(" -> customer notified").toString();
    }
    protected abstract String collectEvidence();
    protected abstract boolean decide(String evidence);
}

class FraudDispute extends DisputeProcess {
    protected String collectEvidence() { return "device+location logs"; }
    protected boolean decide(String e) { return e.contains("location"); }
}

class DuplicateChargeDispute extends DisputeProcess {
    protected String collectEvidence() { return "two identical captures"; }
    protected boolean decide(String e) { return e.startsWith("two"); }
}

// =====================================================================
// MAIN - complete runnable demo
// =====================================================================
class Main {
    static PaymentRequest req(String who, String amt, String tok) {
        return new PaymentRequest(who, "ACC-1", new java.math.BigDecimal(amt), tok);
    }

    public static void main(String[] args) {
        System.out.println("-- Adapter");
        for (PaymentGateway g : java.util.List.of(new StripeLikeAdapter(), new PayuLikeAdapter()))
            System.out.println(g.getClass().getSimpleName() + ": " + g.charge(req("amy", "250.50", "tok")));

        System.out.println("-- Decorator order: Logging OUTSIDE Retry vs Retry OUTSIDE Logging");
        java.util.List<String> logA = new java.util.ArrayList<>(), logB = new java.util.ArrayList<>();
        new LoggingDecorator(new RetryDecorator(new GatewayProcessor(new FlakyGateway(2)), 3), logA, "L")
                .process(req("amy", "10", "t"));
        new RetryDecorator(new LoggingDecorator(new GatewayProcessor(new FlakyGateway(2)), logB, "L"), 3)
                .process(req("amy", "10", "t"));
        System.out.println("A (log outside): " + logA);
        System.out.println("B (log inside) : " + logB);

        System.out.println("-- Decorator order: Logging outside vs inside Validation (audit gap)");
        java.util.List<String> logC = new java.util.ArrayList<>(), logD = new java.util.ArrayList<>();
        new LoggingDecorator(new ValidationDecorator(new GatewayProcessor(new FlakyGateway(0))), logC, "L")
                .process(req("amy", "-5", "t"));
        new ValidationDecorator(new LoggingDecorator(new GatewayProcessor(new FlakyGateway(0)), logD, "L"))
                .process(req("amy", "-5", "t"));
        System.out.println("C (log outside validation): " + logC);
        System.out.println("D (log inside validation) : " + logD + " <- rejected request left no trace");

        System.out.println("-- Proxy and Facade");
        TransactionProcessor secured = new AccessControlProxy(
                new ValidationDecorator(new GatewayProcessor(new PayuLikeAdapter())), java.util.Set.of("amy"));
        System.out.println(secured.process(req("mallory", "10", "t")));
        System.out.println(new BankingFacade(secured).payBill("amy", "ACC-1", 99.0));

        System.out.println("-- Composite, Flyweight, Bridge");
        Account a1 = new Account("amy-sav", "SAVINGS", 1000), a2 = new Account("amy-cur", "CURRENT", 500),
                a3 = new Account("bob-sav", "SAVINGS", 2000), joint = new Account("joint", "SAVINGS", 300);
        AccountGroup amy = new AccountGroup("Amy").add(a1).add(a2).add(joint);
        AccountGroup bob = new AccountGroup("Bob").add(a3).add(joint);   // joint account in TWO groups (a DAG)
        System.out.println("family total (tree assumption) = " + new AccountGroup("Bank").add(amy).add(bob).balance()
                + " <- joint 300 counted twice; true total is 3800");
        System.out.println("flyweight shared: " + (a1.type() == a3.type()) + ", AccountType objects = " + AccountType.cacheSize());
        System.out.println(new TransactionAlert(new SmsChannel(), java.math.BigDecimal.TEN).send("amy"));
        System.out.println(new FraudAlert(new PushChannel()).send("amy"));

        System.out.println("-- State flags and state machine");
        FlagAnalysis.print();
        TxState s = TxState.NEW;
        for (TxEvent e : new TxEvent[]{TxEvent.VALIDATE, TxEvent.AUTHORIZE, TxEvent.CAPTURE, TxEvent.REVERSE}) s = s.on(e);
        System.out.println("lifecycle ends in " + s);
        try { TxState.CAPTURED.on(TxEvent.VALIDATE); }
        catch (IllegalStateException ex) { System.out.println("blocked: " + ex.getMessage()); }

        System.out.println("-- Chain of Responsibility");
        ValidationHandler chain = new AmountLimitHandler(new java.math.BigDecimal("100000"));
        chain.linkWith(new BlockedAccountHandler(java.util.Set.of("ACC-9")));
        System.out.println(chain.check(req("amy", "500", "t")));
        System.out.println(chain.check(req("amy", "500000", "t")));
        System.out.println(chain.check(new PaymentRequest("amy", "ACC-9", java.math.BigDecimal.ONE, "t")));

        System.out.println("-- Observer");
        TransactionPublisher pub = new TransactionPublisher();
        pub.subscribe(e -> System.out.println("SMS: " + e.txId() + " is " + e.state()));
        pub.subscribe(e -> { throw new RuntimeException("email server down"); });
        pub.subscribe(e -> System.out.println("FRAUD-MONITOR saw " + e.amount()));
        pub.publish(new TransactionEvent("T-1", TxState.CAPTURED, new java.math.BigDecimal("999")));

        System.out.println("-- Command (audit log) ");
        AuditedExecutor exec = new AuditedExecutor();
        Account x = new Account("X", "SAVINGS", 100), y = new Account("Y", "SAVINGS", 0);
        exec.run(new TransferCommand(x, y, new java.math.BigDecimal("60")));
        exec.run(new TransferCommand(x, y, new java.math.BigDecimal("60")));   // fails: insufficient funds
        exec.undoLast();
        exec.auditLog.forEach(System.out::println);
        System.out.println("balances X=" + x.balance() + " Y=" + y.balance());

        System.out.println("-- Template Method");
        System.out.println(new FraudDispute().resolve("D-1"));
        System.out.println(new DuplicateChargeDispute().resolve("D-2"));
    }
}
