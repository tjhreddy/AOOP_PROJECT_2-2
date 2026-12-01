/*
 * Case Study 2: E-Commerce Platform
 * SOLID Principles and Creational Design Patterns
 * Advanced OOP with Java - Module M4: Failure as a First-Class Design Concern
 *
 * Compile & run:  javac Main.java && java Main        (Java 17+)
 */

// =====================================================================
// LEGACY (for reference only): one OrderManager, five responsibilities
// =====================================================================
class LegacyOrderManager {
    String createProduct(String type, String name, double price) {
        if (type.equals("BOOK")) { /* new Book */ }
        else if (type.equals("ELECTRONICS")) { /* new Electronics */ }
        else if (type.equals("GROCERY")) { /* new Grocery */ }
        return name;
    }
    double applyDiscount(String customerType, double total) {
        if (customerType.equals("GOLD")) return total * 0.80;
        else if (customerType.equals("SILVER")) return total * 0.90;
        else if (customerType.equals("FESTIVAL")) return total * 0.85;
        return total;
    }
    void pay(String method, double amount) {
        if (method.equals("CARD")) { /* card gateway */ }
        else if (method.equals("UPI")) { /* upi */ }
        else if (method.equals("COD")) { /* cash on delivery */ }
    }
    String invoice(Object order) { return "INVOICE..."; }
    void scheduleDelivery(String type, Object order) {
        if (type.equals("STANDARD")) { /* ... */ }
        else if (type.equals("EXPRESS")) { /* ... */ }
    }
}

// =====================================================================
// SHARED DOMAIN BASICS
// =====================================================================
record Money(long paise) {
    static Money rupees(double r) { return new Money(Math.round(r * 100)); }
    Money times(double f) { return new Money(Math.round(paise * f)); }
    Money plus(Money o) { return new Money(paise + o.paise); }
    Money minus(Money o) { return new Money(paise - o.paise); }
    @Override public String toString() { return String.format("Rs %.2f", paise / 100.0); }
}

record LineItem(String sku, int qty, Money unitPrice) {
    Money total() { return new Money(unitPrice.paise() * qty); }
}

// =====================================================================
// Q2: DISCOUNT MODULE (LSP)
// =====================================================================
/** Contract: returns the discount AMOUNT, never negative, never more than the subtotal. */
interface DiscountPolicy { Money discountFor(Money subtotal); }

class NoDiscount implements DiscountPolicy {
    public Money discountFor(Money s) { return new Money(0); }
}

class PercentageDiscount implements DiscountPolicy {
    private final double pct;
    PercentageDiscount(double pct) {
        if (pct < 0 || pct > 1) throw new IllegalArgumentException("pct must be 0..1");
        this.pct = pct;
    }
    public Money discountFor(Money s) { return s.times(pct); }
}

class FlatDiscount implements DiscountPolicy {
    private final Money off;
    FlatDiscount(Money off) { this.off = off; }
    public Money discountFor(Money s) { return off.paise() > s.paise() ? s : off; } // never exceeds subtotal (LSP)
}

// =====================================================================
// Q2: PAYMENT MODULE (ISP + LSP)
// =====================================================================
interface PaymentMethod { PaymentResult pay(Money amount); }        // every method can pay
interface Refundable { PaymentResult refund(Money amount); }        // only some can refund
interface Verifiable { boolean verifyOtp(String otp); }             // only some need OTP
record PaymentResult(boolean success, String reference) {}

class CardPayment implements PaymentMethod, Refundable, Verifiable {
    public PaymentResult pay(Money a) { return new PaymentResult(true, "CARD-" + a.paise()); }
    public PaymentResult refund(Money a) { return new PaymentResult(true, "CARD-REF-" + a.paise()); }
    public boolean verifyOtp(String otp) { return otp != null && otp.length() == 6; }
}

class UpiPayment implements PaymentMethod, Refundable {
    public PaymentResult pay(Money a) { return new PaymentResult(true, "UPI-" + a.paise()); }
    public PaymentResult refund(Money a) { return new PaymentResult(true, "UPI-REF-" + a.paise()); }
}

class CashOnDelivery implements PaymentMethod {   // NOT Refundable: no fake refund() that throws
    public PaymentResult pay(Money a) { return new PaymentResult(true, "COD-" + a.paise()); }
}

// =====================================================================
// Q3: COMPOSITION - 3 payments + 4 deliveries cover 12 combinations
// =====================================================================
interface DeliveryMethod { String schedule(String orderId); }
class StandardDelivery implements DeliveryMethod { public String schedule(String id) { return id + " in 5 days"; } }
class ExpressDelivery implements DeliveryMethod { public String schedule(String id) { return id + " in 1 day"; } }
class SameDayDelivery implements DeliveryMethod { public String schedule(String id) { return id + " today"; } }
class StorePickup implements DeliveryMethod { public String schedule(String id) { return id + " pickup"; } }

/** Checkout is closed for modification: 3 + 4 classes cover 12 combinations. */
class Checkout {
    private final PaymentMethod payment; private final DeliveryMethod delivery;
    Checkout(PaymentMethod payment, DeliveryMethod delivery) { this.payment = payment; this.delivery = delivery; }
    String complete(String orderId, Money amount) {
        PaymentResult r = payment.pay(amount);
        return r.success() ? delivery.schedule(orderId) + " [" + r.reference() + "]" : "payment failed";
    }
}

// =====================================================================
// Q4: FACTORY METHOD - product creation
// =====================================================================
abstract class Product {
    final String name; final Money price;
    Product(String name, Money price) { this.name = name; this.price = price; }
    abstract String category();
}
class Book extends Product { Book(String n, Money p) { super(n, p); } String category() { return "BOOK"; } }
class Electronics extends Product { Electronics(String n, Money p) { super(n, p); } String category() { return "ELECTRONICS"; } }
class Grocery extends Product { Grocery(String n, Money p) { super(n, p); } String category() { return "GROCERY"; } }

/** Creator declares the factory method; each subclass decides which Product to instantiate. */
abstract class ProductCreator {
    abstract Product create(String name, Money price);          // the factory method
    Product register(String name, Money price) {                // shared workflow using it
        Product p = create(name, price);
        System.out.println("registered " + p.category() + ": " + p.name);
        return p;
    }
}
class BookCreator extends ProductCreator { Product create(String n, Money p) { return new Book(n, p); } }
class ElectronicsCreator extends ProductCreator { Product create(String n, Money p) { return new Electronics(n, p); } }
class GroceryCreator extends ProductCreator { Product create(String n, Money p) { return new Grocery(n, p); } }

// =====================================================================
// Q4: ABSTRACT FACTORY - consistent regional families
// =====================================================================
interface Tax { Money taxOn(Money amount); }
interface Currency { String format(Money m); }
interface Invoice { String render(String orderId, Money total); }

/** One factory = one consistent family (tax + currency + invoice style for a region). */
interface RegionFactory { Tax tax(); Currency currency(); Invoice invoice(); }

class IndiaFactory implements RegionFactory {
    public Tax tax() { return a -> a.times(0.18); }                                   // GST 18%
    public Currency currency() { return m -> String.format("Rs %.2f", m.paise() / 100.0); }
    public Invoice invoice() { return (id, t) -> "GST-INVOICE " + id + " : " + currency().format(t); }
}

class UsFactory implements RegionFactory {
    public Tax tax() { return a -> a.times(0.07); }                                   // sales tax 7%
    public Currency currency() { return m -> String.format("$%.2f", m.paise() / 100.0); }
    public Invoice invoice() { return (id, t) -> "RECEIPT " + id + " : " + currency().format(t); }
}

// =====================================================================
// Q4: BUILDER - order construction
// =====================================================================
final class Order {
    final String id; final java.util.List<LineItem> items; final DiscountPolicy discount;
    final PaymentMethod payment; final DeliveryMethod delivery; final String giftMessage;

    private Order(Builder b) {
        id = b.id; items = java.util.List.copyOf(b.items); discount = b.discount;
        payment = b.payment; delivery = b.delivery; giftMessage = b.giftMessage;
    }

    Money subtotal() { return items.stream().map(LineItem::total).reduce(new Money(0), Money::plus); }
    Money payable() { return subtotal().minus(discount.discountFor(subtotal())); }

    static Builder builder(String id) { return new Builder(id); }

    static final class Builder {
        private final String id; private final java.util.List<LineItem> items = new java.util.ArrayList<>();
        private DiscountPolicy discount = new NoDiscount();                  // sensible defaults
        private PaymentMethod payment; private DeliveryMethod delivery = new StandardDelivery();
        private String giftMessage;

        private Builder(String id) { this.id = id; }
        Builder item(String sku, int qty, Money price) { items.add(new LineItem(sku, qty, price)); return this; }
        Builder discount(DiscountPolicy d) { this.discount = d; return this; }
        Builder payment(PaymentMethod p) { this.payment = p; return this; }
        Builder delivery(DeliveryMethod d) { this.delivery = d; return this; }
        Builder gift(String msg) { this.giftMessage = msg; return this; }

        Order build() {   // validate once, produce an immutable Order
            if (items.isEmpty()) throw new IllegalStateException("order needs at least one item");
            if (payment == null) throw new IllegalStateException("payment method required");
            return new Order(this);
        }
    }
}

// =====================================================================
// Q5: SINGLETON (and its costs) vs DEPENDENCY INJECTION, PROTOTYPE, POOL
// =====================================================================
/** Singleton: classic form shows all four costs. */
class PricingConfigSingleton {
    private static final PricingConfigSingleton INSTANCE = new PricingConfigSingleton();
    private double taxRate = 0.18;                       // (1) global mutable state
    private PricingConfigSingleton() {}
    static PricingConfigSingleton getInstance() { return INSTANCE; }
    double taxRate() { return taxRate; }
    void setTaxRate(double r) { taxRate = r; }           // any code anywhere can change it
}

class TaxCalculatorHidden {
    double tax(double amount) {                          // (2) hidden dependency: signature lies
        return amount * PricingConfigSingleton.getInstance().taxRate();
    }
}

/** DI replacement: same sharing, explicit dependency, lifetime owned by the composition root. */
class TaxCalculator {
    private final double rate;
    TaxCalculator(double rate) { this.rate = rate; }     // dependency is visible and replaceable
    double tax(double amount) { return amount * rate; }
}

/** Prototype: clone a pre-configured, expensive-to-build template. */
class ProductTemplate implements Cloneable {
    String name; java.util.List<String> attributes = new java.util.ArrayList<>();
    ProductTemplate copy() {
        try {
            ProductTemplate c = (ProductTemplate) super.clone();
            c.attributes = new java.util.ArrayList<>(attributes);   // deep-copy mutable state
            return c;
        } catch (CloneNotSupportedException e) { throw new AssertionError(e); }
    }
}

/** Object Pool: reuse genuinely expensive, resettable objects (connections, PDF engines). */
class SimplePool<T> {
    private final java.util.Deque<T> free = new java.util.ArrayDeque<>();
    SimplePool(java.util.function.Supplier<T> factory, int size) { for (int i = 0; i < size; i++) free.push(factory.get()); }
    synchronized T acquire() {
        if (free.isEmpty()) throw new IllegalStateException("pool exhausted");
        return free.pop();
    }
    synchronized void release(T t) { free.push(t); }
}

// =====================================================================
// MAIN - runs everything together
// =====================================================================
class Main {
    public static void main(String[] args) {
        // Discounts: LSP - every policy honours the same contract
        Money subtotal = Money.rupees(1000);
        for (DiscountPolicy p : java.util.List.of(new NoDiscount(), new PercentageDiscount(0.10),
                new FlatDiscount(Money.rupees(5000))))
            System.out.println(p.getClass().getSimpleName() + " -> " + p.discountFor(subtotal));

        // Factory Method
        new BookCreator().register("Clean Code", Money.rupees(450));
        new ElectronicsCreator().register("Headphones", Money.rupees(2999));

        // Abstract Factory
        RegionFactory region = new IndiaFactory();
        Money t = Money.rupees(2000);
        System.out.println(region.invoice().render("A-7", t.plus(region.tax().taxOn(t))));

        // Builder + composition (12 combinations from 3 + 4 classes)
        Order o = Order.builder("A-7")
                .item("BK-1", 2, Money.rupees(450)).item("EL-9", 1, Money.rupees(2999))
                .discount(new PercentageDiscount(0.10)).payment(new UpiPayment())
                .delivery(new ExpressDelivery()).gift("Happy Birthday").build();
        System.out.println("payable = " + o.payable());
        System.out.println(new Checkout(o.payment, o.delivery).complete(o.id, o.payable()));
        try { Order.builder("bad").build(); }
        catch (IllegalStateException e) { System.out.println("rejected: " + e.getMessage()); }

        // Singleton vs DI
        PricingConfigSingleton.getInstance().setTaxRate(0.28);   // silently changes every caller
        System.out.println("singleton tax on 100 = " + new TaxCalculatorHidden().tax(100));
        System.out.println("DI tax on 100 = " + new TaxCalculator(0.18).tax(100));

        // Prototype and Pool
        ProductTemplate base = new ProductTemplate(); base.name = "T-Shirt"; base.attributes.add("cotton");
        ProductTemplate copy = base.copy(); copy.attributes.add("blue");
        System.out.println(base.attributes + " vs " + copy.attributes);
        SimplePool<StringBuilder> pool = new SimplePool<>(StringBuilder::new, 2);
        StringBuilder sb = pool.acquire(); sb.append("render"); sb.setLength(0); pool.release(sb);
        System.out.println("pool ok");
    }
}
