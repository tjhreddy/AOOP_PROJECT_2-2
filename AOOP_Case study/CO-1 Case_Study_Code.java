// CO-1: Bank Account and Money Transfers
// Consolidated Java code listings extracted from the supplied case-study PDF.
// Individual examples may define separate public classes and may require imports.

// ===== Money, account domain classes and BankAccount implementation =====
accounts too, only the requireAllowed method below changes.
Classes
public final class Money implements Comparable<Money> {
private final long amountInPaise;
private final String currency;
public Money(long amountInPaise, String currency) {
if (currency == null || currency.isBlank()) throw new IllegalArgumentException("currency is required");
this.amountInPaise = amountInPaise;
this.currency = currency;
}
public static Money inr(long paise) { return new Money(paise, "INR"); }
public static Money zero(String currency) { return new Money(0, currency); }
public Money add(Money other)
{ sameCurrency(other); return new Money(Math.addExact(amountInPaise,
other.amountInPaise), currency); }
public Money subtract(Money other) { sameCurrency(other); return new
Money(Math.subtractExact(amountInPaise, other.amountInPaise), currency); }
public Money negate()
{ return new Money(Math.negateExact(amountInPaise), currency); }
public boolean isPositive()
{ return amountInPaise > 0; }
public boolean isZero()
{ return amountInPaise == 0; }
public String currency()
{ return currency; }
private void sameCurrency(Money o) {
if (!currency.equals(o.currency)) throw new IllegalArgumentException("currency mismatch");
}
@Override public int compareTo(Money o) { sameCurrency(o); return Long.compare(amountInPaise,
o.amountInPaise); }
@Override public boolean equals(Object o) {
return o instanceof Money m && m.amountInPaise == amountInPaise && m.currency.equals(currency);
}
@Override public int hashCode() { return Objects.hash(amountInPaise, currency); }
@Override public String toString() { return String.format("%s %d.%02d", currency, amountInPaise / 100,
Math.abs(amountInPaise % 100)); }
}
public enum AccountStatus { ACTIVE, FROZEN, CLOSED }
public enum TransactionType {
DEPOSIT(true), WITHDRAWAL(false), TRANSFER_IN(true), TRANSFER_OUT(false), REVERSAL(true);
private final boolean credit;
TransactionType(boolean credit) { this.credit = credit; }
public boolean isCredit() { return credit; }
}
public class InsufficientFundsException extends RuntimeException {
public InsufficientFundsException(String msg) { super(msg); }
}
public final class LedgerEntry {
private final String transactionId;
private final TransactionType transactionType;
private final Money amount;
private final Instant timestamp;
private final Money balanceAfter;
private final String reference;

}

// transfer id, or null

LedgerEntry(String id, TransactionType type, Money amount, Instant ts, Money balanceAfter, String
reference) {
this.transactionId = id; this.transactionType = type; this.amount = amount;
this.timestamp = ts; this.balanceAfter = balanceAfter; this.reference = reference;
}
public String transactionId() { return transactionId; }
public TransactionType type() { return transactionType; }
public Money amount() { return amount; }
public Instant timestamp() { return timestamp; }
public Money balanceAfter() { return balanceAfter; }
public String reference() { return reference; }
public Money signedAmount() { return transactionType.isCredit() ? amount : amount.negate(); }
// no setters: entries cannot change

public class BankAccount {
private final String accountNumber;
private Money balance;
private final Money overdraftLimit;
private AccountStatus status = AccountStatus.ACTIVE;
private final List<LedgerEntry> ledger = new ArrayList<>();
public BankAccount(String accountNumber, String currency, Money overdraftLimit) {

Bank Account Case Study - Answers

Page 3


if (accountNumber == null || accountNumber.isBlank()) throw new IllegalArgumentException("account
number required");
if (overdraftLimit == null || overdraftLimit.compareTo(Money.zero(currency)) < 0)
throw new IllegalArgumentException("overdraft limit must be zero or more");
this.accountNumber = accountNumber;
this.overdraftLimit = overdraftLimit;
this.balance = Money.zero(currency);
}
public synchronized LedgerEntry deposit(Money amount) { return post(TransactionType.DEPOSIT, amount,
null); }
public synchronized LedgerEntry withdraw(Money amount) { return post(TransactionType.WITHDRAWAL, amount,
null); }
/** The single place where money moves. Package-private so only FundTransfer can use the transfer types. */
synchronized LedgerEntry post(TransactionType type, Money amount, String reference) {
if (amount == null || !amount.isPositive()) throw new IllegalArgumentException("amount must be greater
than zero");
requireAllowed(type);
Money newBalance = balance.add(type.isCredit() ? amount : amount.negate());
if (newBalance.compareTo(overdraftLimit.negate()) < 0)
throw new InsufficientFundsException("overdraft limit exceeded on " + accountNumber);
// state changes only after every check passed
balance = newBalance;
LedgerEntry e = new LedgerEntry(UUID.randomUUID().toString(), type, amount, Instant.now(), newBalance,
reference);
ledger.add(e);
return e;
}
private void requireAllowed(TransactionType type) {
if (status == AccountStatus.CLOSED) throw new IllegalStateException("account is closed");
if (status == AccountStatus.FROZEN && !type.isCredit()) throw new IllegalStateException("account is
frozen");
}
public synchronized void freeze() {
if (status != AccountStatus.ACTIVE) throw new IllegalStateException("only an active account can be
frozen");
status = AccountStatus.FROZEN;
}
public synchronized void unfreeze() {
if (status != AccountStatus.FROZEN) throw new IllegalStateException("account is not frozen");
status = AccountStatus.ACTIVE;
}
public synchronized void close() {
if (status == AccountStatus.CLOSED) throw new IllegalStateException("already closed");
if (!balance.isZero()) throw new IllegalStateException("balance must be zero to close");
status = AccountStatus.CLOSED;
}
public String accountNumber()
{ return accountNumber; }
// Money is immutable, so this is safe to hand out
public synchronized Money getBalance() { return balance; }
public synchronized AccountStatus getStatus() { return status; }
public synchronized List<LedgerEntry> getLedger() { return List.copyOf(ledger); }

// read-only snapshot

/** Invariant 6: balance equals the sum of the ledger. */
public synchronized boolean isConsistent() {
Money sum = Money.zero(balance.currency());
for (LedgerEntry e : ledger) sum = sum.add(e.signedAmount());
return sum.equals(balance);
}
}

How the design meets each requirement
Requirement

Mechanism in the code

// ===== FundTransfer implementation =====

-

Idempotency. The transfer has a unique transferId. A repeated request with the same id returns the earlier
result instead of moving money again.
public class FundTransfer {
public enum State { PENDING, COMPLETED, FAILED }
private final String transferId;
private final BankAccount source;
private final BankAccount destination;
private final Money amount;
private State state = State.PENDING;
public FundTransfer(String transferId, BankAccount source, BankAccount destination, Money amount) {
if (source.accountNumber().equals(destination.accountNumber()))
throw new IllegalArgumentException("source and destination must differ");
if (amount == null || !amount.isPositive()) throw new IllegalArgumentException("amount must be greater
than zero");
this.transferId = transferId; this.source = source; this.destination = destination; this.amount =
amount;
}
public synchronized State transfer() {
if (state == State.COMPLETED) return state;
// idempotent: a retry moves nothing
if (state == State.FAILED) throw new IllegalStateException("transfer already failed: " + transferId);
BankAccount first = source.accountNumber().compareTo(destination.accountNumber()) < 0 ? source :
destination;
BankAccount second = first == source ? destination : source;
// fixed lock order prevents deadlock
synchronized (first) {
synchronized (second) {
try {
// leg 1: may throw, nothing changed yet
source.post(TransactionType.TRANSFER_OUT, amount, transferId);
} catch (RuntimeException e) {
state = State.FAILED; throw e;
}
try {
destination.post(TransactionType.TRANSFER_IN, amount, transferId); // leg 2
} catch (RuntimeException e) {
// compensate: give the money back
source.post(TransactionType.REVERSAL, amount, transferId);
state = State.FAILED; throw e;
}
state = State.COMPLETED;
}
}
return state;
}

// ===== Persistent transaction example =====
public synchronized State state() { return state; }
}

The class above protects against failures that are exceptions inside the running program. A crash of the whole
process cannot be handled by Java code alone, because the process is gone; that case is covered by the database
transaction below.
// Persistent version: debit, credit, ledger rows and status change commit together
conn.setAutoCommit(false);
try {
// unique key on transfer_id gives idempotency
insertTransfer(conn, transferId, from, to, amount, "PENDING");
updateBalance(conn, from, -amount); insertLedger(conn, from, "TRANSFER_OUT", amount, transferId);
updateBalance(conn, to,
+amount); insertLedger(conn, to,
"TRANSFER_IN", amount, transferId);
markTransfer(conn, transferId, "COMPLETED");
conn.commit();
// all or nothing
} catch (Exception e) {
conn.rollback();
// nothing is visible

