package muntreasury.logic;

import muntreasury.data.DatabaseManager;
import muntreasury.model.HistoryEntry;
import muntreasury.model.Member;
import muntreasury.model.Money;
import muntreasury.model.SummaryRow;
import muntreasury.model.Transaction;
import muntreasury.model.TransactionType;
import muntreasury.model.Transfer;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The club's books: members, every transaction ever recorded, and each member's balance.
 * All changes go through here so the rules (no negative amounts, no overspending) are always checked.
 */
public class Ledger {
    private static final int MAX_NAME_LENGTH = 60;
    private static final int MAX_NOTE_LENGTH = 500;

    private final DatabaseManager db;
    private final Map<Integer, Member> members = new LinkedHashMap<>();
    private final ArrayList<Transaction> transactions = new ArrayList<>();
    private final HashMap<Integer, Long> balances = new HashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();

    public Ledger(DatabaseManager db) {
        this.db = db;
        for (Member m : db.loadMembers()) {
            members.put(m.getId(), m);
        }
        transactions.addAll(db.loadTransactions());
        recalculate();
    }

    /** Registers code to run whenever anything changes, e.g. to refresh the screen. */
    public void addChangeListener(Runnable listener) {
        listeners.add(listener);
    }

    private void fireChanged() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    // ---------- Balances ----------

    private static HashMap<Integer, Long> computeBalances(List<Transaction> list) {
        HashMap<Integer, Long> result = new HashMap<>();
        for (Transaction t : list) {
            if (!t.isVoided()) {
                t.applyTo(result);
            }
        }
        return result;
    }

    private void recalculate() {
        balances.clear();
        balances.putAll(computeBalances(transactions));
    }

    public long getBalance(int memberId) {
        return balances.getOrDefault(memberId, 0L);
    }

    /** Total money the club has, across every member. */
    public long getClubTotal() {
        long total = 0;
        for (long cents : balances.values()) {
            total += cents;
        }
        return total;
    }

    // ---------- Members ----------

    /** Current members, sorted by name. */
    public List<Member> getActiveMembers() {
        List<Member> result = new ArrayList<>();
        for (Member m : members.values()) {
            if (m.isActive()) {
                result.add(m);
            }
        }
        result.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return result;
    }

    public Member getMember(int id) {
        return members.get(id);
    }

    public String memberName(int id) {
        Member m = members.get(id);
        return m == null ? "#" + id : m.getName();
    }

    public Member addMember(String name) throws ValidationException {
        String clean = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (clean.isEmpty()) {
            throw new ValidationException("Enter the member's name.");
        }
        if (clean.length() > MAX_NAME_LENGTH) {
            throw new ValidationException("Names can be at most " + MAX_NAME_LENGTH + " characters.");
        }
        for (Member m : members.values()) {
            if (m.getName().equalsIgnoreCase(clean)) {
                if (m.isActive()) {
                    throw new ValidationException(m.getName() + " is already a member.");
                }
                // Someone who was removed before: bring them back so their history stays linked
                db.setMemberActive(m.getId(), true);
                m.setActive(true);
                db.logHistory("Member re-added", null, m.getName());
                fireChanged();
                return m;
            }
        }
        Member added = db.insertMember(clean);
        members.put(added.getId(), added);
        db.logHistory("Member added", null, clean);
        fireChanged();
        return added;
    }

    /** Removes a member. They must hand over all club money they hold first. */
    public void removeMember(int memberId) throws ValidationException {
        Member m = requireActiveMember(memberId, "Member");
        long balance = getBalance(memberId);
        if (balance != 0) {
            throw new ValidationException(m.getName() + " still holds " + Money.format(balance)
                    + ". Transfer it to another member before removing them.");
        }
        db.setMemberActive(memberId, false);
        m.setActive(false);
        db.logHistory("Member removed", null, m.getName());
        fireChanged();
    }

    // ---------- Transactions ----------

    /** Every transaction, including voided ones, oldest first. */
    public List<Transaction> getAllTransactions() {
        return Collections.unmodifiableList(transactions);
    }

    public Transaction getTransaction(int id) {
        for (Transaction t : transactions) {
            if (t.getId() == id) {
                return t;
            }
        }
        return null;
    }

    /** Records a new income, expense or transfer after checking it is valid. */
    public void record(Transaction t) throws LedgerException {
        validate(t);
        HashMap<Integer, Long> after = computeBalances(transactions);
        t.applyTo(after);
        checkNoNegativeBalances(after, t, true);
        db.inTransaction(() -> {
            db.insertTransaction(t);
            db.logHistory("Added", t.getId(), describe(t));
        });
        transactions.add(t);
        recalculate();
        fireChanged();
    }

    /**
     * Replaces a transaction with a corrected version. The old one is kept, marked as voided,
     * and the new one remembers which one it replaced, so nothing is lost.
     */
    public void edit(int oldId, Transaction replacement, String reason) throws LedgerException {
        Transaction old = requireCurrentTransaction(oldId);
        validate(replacement);
        List<Transaction> candidate = new ArrayList<>(transactions);
        candidate.remove(old);
        candidate.add(replacement);
        checkNoNegativeBalances(computeBalances(candidate), replacement, false);
        replacement.setReplacesId(oldId);
        String details = "#" + oldId + " was: " + describe(old) + "  ->  now: " + describe(replacement)
                + reasonSuffix(reason);
        db.inTransaction(() -> {
            db.markVoided(oldId);
            db.insertTransaction(replacement);
            db.logHistory("Edited", replacement.getId(), details);
        });
        old.setVoided(true);
        transactions.add(replacement);
        recalculate();
        fireChanged();
    }

    /** Cancels a transaction. It stays in the records, marked as voided. */
    public void voidTransaction(int id, String reason) throws LedgerException {
        Transaction t = requireCurrentTransaction(id);
        List<Transaction> candidate = new ArrayList<>(transactions);
        candidate.remove(t);
        checkNoNegativeBalances(computeBalances(candidate), null, false);
        db.inTransaction(() -> {
            db.markVoided(id);
            db.logHistory("Voided", id, describe(t) + reasonSuffix(reason));
        });
        t.setVoided(true);
        recalculate();
        fireChanged();
    }

    /** The id of the transaction that replaced this one, or null if it was not edited. */
    public Integer findReplacement(int id) {
        for (Transaction t : transactions) {
            if (t.getReplacesId() != null && t.getReplacesId() == id) {
                return t.getId();
            }
        }
        return null;
    }

    /** A short status for the table: Active, Voided, or Edited. */
    public String statusOf(Transaction t) {
        if (t.isVoided()) {
            Integer replacement = findReplacement(t.getId());
            return replacement != null ? "Edited (see #" + replacement + ")" : "Voided";
        }
        return t.getReplacesId() != null ? "Corrects #" + t.getReplacesId() : "Active";
    }

    public List<Transaction> filter(TransactionFilter filter, SortOrder order) {
        List<Transaction> result = new ArrayList<>();
        for (Transaction t : transactions) {
            if (filter.matches(t, this::memberName)) {
                result.add(t);
            }
        }
        MergeSort.sort(result, order.comparator(this::memberName));
        return result;
    }

    public String describeMembers(Transaction t) {
        if (t instanceof Transfer) {
            Transfer tr = (Transfer) t;
            return memberName(tr.getFromMemberId()) + " → " + memberName(tr.getToMemberId());
        }
        return memberName(t.getMemberId());
    }

    public String describe(Transaction t) {
        StringBuilder sb = new StringBuilder()
                .append(t.getType().getLabel()).append(' ')
                .append(Money.format(t.getAmountCents())).append(", ")
                .append(t.getCategory().getLabel()).append(", ")
                .append(describeMembers(t)).append(", ")
                .append(t.getDate());
        if (!t.getNote().isEmpty()) {
            sb.append(", \"").append(t.getNote()).append('"');
        }
        return sb.toString();
    }

    // ---------- Reports and history ----------

    public List<SummaryRow> summaryByCategory() {
        return db.summaryByCategory();
    }

    public List<SummaryRow> summaryByMonth() {
        return db.summaryByMonth();
    }

    public List<HistoryEntry> getHistory() {
        return db.loadHistory();
    }

    public Path getDataFile() {
        return db.getFile();
    }

    // ---------- Validation ----------

    private void validate(Transaction t) throws ValidationException {
        if (t.getDate() == null) {
            throw new ValidationException("Enter a date.");
        }
        if (t.getDate().isAfter(LocalDate.now())) {
            throw new ValidationException("The date can't be in the future.");
        }
        if (t.getAmountCents() <= 0) {
            throw new ValidationException("The amount must be more than $0.00.");
        }
        if (t.getCategory() == null || !t.getCategory().appliesTo(t.getType())) {
            throw new ValidationException("Pick a category that fits this " + t.getType().getLabel().toLowerCase() + ".");
        }
        if (t.getNote().length() > MAX_NOTE_LENGTH) {
            throw new ValidationException("Notes can be at most " + MAX_NOTE_LENGTH + " characters.");
        }
        if (t instanceof Transfer) {
            Transfer tr = (Transfer) t;
            requireActiveMember(tr.getFromMemberId(), "The sender");
            requireActiveMember(tr.getToMemberId(), "The receiver");
            if (tr.getFromMemberId() == tr.getToMemberId()) {
                throw new ValidationException("A transfer needs two different members.");
            }
        } else {
            requireActiveMember(t.getMemberId(), "The member");
        }
    }

    private Member requireActiveMember(int id, String role) throws ValidationException {
        Member m = members.get(id);
        if (m == null) {
            throw new ValidationException(role + " was not found.");
        }
        if (!m.isActive()) {
            throw new ValidationException(m.getName() + " has been removed. Add them back first.");
        }
        return m;
    }

    private Transaction requireCurrentTransaction(int id) throws ValidationException {
        Transaction t = getTransaction(id);
        if (t == null) {
            throw new ValidationException("Transaction #" + id + " was not found.");
        }
        if (t.isVoided()) {
            throw new ValidationException("Transaction #" + id + " has already been voided or edited.");
        }
        for (Member m : members.values()) {
            if (!m.isActive() && t.involves(m.getId())) {
                throw new ValidationException("This transaction involves " + m.getName()
                        + ", who has been removed. Add them back first.");
            }
        }
        return t;
    }

    /**
     * Makes sure nobody would end up holding less than $0.
     *
     * @param cause the transaction being added or edited, used for a clearer message
     * @param isNew true when recording a brand-new transaction
     */
    private void checkNoNegativeBalances(Map<Integer, Long> after, Transaction cause, boolean isNew)
            throws InsufficientFundsException {
        for (Map.Entry<Integer, Long> entry : after.entrySet()) {
            long balance = entry.getValue();
            if (balance >= 0) {
                continue;
            }
            Member m = members.get(entry.getKey());
            String name = memberName(entry.getKey());
            String message;
            if (isNew && cause != null && cause.getMemberId() == entry.getKey()) {
                String verb = cause.getType() == TransactionType.TRANSFER ? "hand over" : "spend";
                message = name + " only holds " + Money.format(getBalance(entry.getKey()))
                        + ", so they can't " + verb + " " + Money.format(cause.getAmountCents()) + ".";
            } else {
                message = "This would leave " + name + " holding " + Money.format(balance)
                        + ". Nobody can hold less than $0.00.";
            }
            throw new InsufficientFundsException(message, m, -balance);
        }
    }

    private static String reasonSuffix(String reason) {
        return reason == null || reason.isBlank() ? "" : "  (reason: " + reason.trim() + ")";
    }
}
