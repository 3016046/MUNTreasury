package muntreasury.model;

import java.time.LocalDate;
import java.util.Map;

/**
 * One movement of club money. Subclasses decide how it changes member balances.
 * Transactions are never deleted: a voided or edited transaction is kept and marked.
 */
public abstract class Transaction {
    private int id;
    private final LocalDate date;
    private final long amountCents;
    private final Category category;
    private final int memberId;
    private final String note;
    private boolean voided;
    private Integer replacesId;

    protected Transaction(LocalDate date, long amountCents, Category category, int memberId, String note) {
        this.date = date;
        this.amountCents = amountCents;
        this.category = category;
        this.memberId = memberId;
        this.note = note == null ? "" : note.trim();
    }

    public abstract TransactionType getType();

    /** Adds this transaction's effect to the balances map (member id to cents). */
    public abstract void applyTo(Map<Integer, Long> balances);

    /** True if the member gains or loses money in this transaction. */
    public boolean involves(int memberId) {
        return this.memberId == memberId;
    }

    /** How much the club as a whole gains (+) or loses (-). Transfers are 0. */
    public abstract long clubEffect();

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public LocalDate getDate() {
        return date;
    }

    public long getAmountCents() {
        return amountCents;
    }

    public Category getCategory() {
        return category;
    }

    /** The member who received (income), paid (expense) or sent (transfer) the money. */
    public int getMemberId() {
        return memberId;
    }

    public String getNote() {
        return note;
    }

    public boolean isVoided() {
        return voided;
    }

    public void setVoided(boolean voided) {
        this.voided = voided;
    }

    /** If this transaction is an edited version of an older one, the older one's id. */
    public Integer getReplacesId() {
        return replacesId;
    }

    public void setReplacesId(Integer replacesId) {
        this.replacesId = replacesId;
    }
}
