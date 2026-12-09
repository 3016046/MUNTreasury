package muntreasury.logic;

import muntreasury.model.Transaction;

import java.util.Comparator;
import java.util.function.IntFunction;

/** The ways the transaction list can be sorted, each with its own Comparator. */
public enum SortOrder {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    AMOUNT_HIGH("Largest amount"),
    AMOUNT_LOW("Smallest amount"),
    CATEGORY("Category"),
    MEMBER("Member");

    private final String label;

    SortOrder(String label) {
        this.label = label;
    }

    /** Builds the comparator. memberName looks up a member's name from their id. */
    public Comparator<Transaction> comparator(IntFunction<String> memberName) {
        Comparator<Transaction> byDate = Comparator.comparing(Transaction::getDate)
                .thenComparingInt(Transaction::getId);
        switch (this) {
            case OLDEST:
                return byDate;
            case AMOUNT_HIGH:
                return Comparator.comparingLong(Transaction::getAmountCents).reversed().thenComparing(byDate.reversed());
            case AMOUNT_LOW:
                return Comparator.comparingLong(Transaction::getAmountCents).thenComparing(byDate.reversed());
            case CATEGORY:
                return Comparator.comparing((Transaction t) -> t.getCategory().getLabel())
                        .thenComparing(byDate.reversed());
            case MEMBER:
                return Comparator.comparing((Transaction t) -> memberName.apply(t.getMemberId()),
                        String.CASE_INSENSITIVE_ORDER).thenComparing(byDate.reversed());
            default:
                return byDate.reversed();
        }
    }

    @Override
    public String toString() {
        return label;
    }
}
