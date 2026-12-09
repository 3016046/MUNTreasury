package muntreasury.model;

/** One row of a spending report: a category or month with its income and expense totals. */
public record SummaryRow(String label, long incomeCents, long expenseCents) {
    public long netCents() {
        return incomeCents - expenseCents;
    }
}
