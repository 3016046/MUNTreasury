package muntreasury.model;

import java.util.ArrayList;
import java.util.List;

/** What a transaction was for. Each category applies to income, expenses, or both. */
public enum Category {
    DUES("Dues", true, false),
    FUNDRAISING("Fundraising", true, false),
    DONATION("Donation", true, false),
    REFUND("Refund", true, false),
    CONFERENCE_FEES("Conference fees", false, true),
    TRAVEL("Travel", false, true),
    LODGING("Lodging", false, true),
    FOOD("Food", false, true),
    SUPPLIES("Supplies", false, true),
    PRINTING("Printing", false, true),
    EVENT("Club event", false, true),
    OTHER("Other", true, true),
    TRANSFER("Transfer", false, false);

    private final String label;
    private final boolean forIncome;
    private final boolean forExpense;

    Category(String label, boolean forIncome, boolean forExpense) {
        this.label = label;
        this.forIncome = forIncome;
        this.forExpense = forExpense;
    }

    public String getLabel() {
        return label;
    }

    /** True if this category makes sense for the given kind of transaction. */
    public boolean appliesTo(TransactionType type) {
        switch (type) {
            case INCOME:
                return forIncome;
            case EXPENSE:
                return forExpense;
            default:
                return this == TRANSFER;
        }
    }

    public static List<Category> forType(TransactionType type) {
        List<Category> result = new ArrayList<>();
        for (Category c : values()) {
            if (c.appliesTo(type)) {
                result.add(c);
            }
        }
        return result;
    }

    @Override
    public String toString() {
        return label;
    }
}
