package muntreasury.logic;

import muntreasury.model.Money;
import muntreasury.model.SummaryRow;
import muntreasury.model.Transaction;

import java.util.List;

/** Writes transactions and reports as CSV files that open in Excel or Google Sheets. */
public final class CsvExporter {
    private CsvExporter() {
    }

    public static String transactions(List<Transaction> transactions, Ledger ledger) {
        StringBuilder out = new StringBuilder("ID,Date,Type,Category,Member(s),Amount,Note,Status\r\n");
        for (Transaction t : transactions) {
            out.append(String.join(",",
                    String.valueOf(t.getId()),
                    t.getDate().toString(),
                    t.getType().getLabel(),
                    escape(t.getCategory().getLabel()),
                    escape(ledger.describeMembers(t)),
                    Money.plain(t.getAmountCents()),
                    escape(t.getNote()),
                    escape(ledger.statusOf(t)))).append("\r\n");
        }
        return out.toString();
    }

    public static String summary(String labelHeader, List<SummaryRow> rows) {
        StringBuilder out = new StringBuilder(escape(labelHeader) + ",Income,Expenses,Net\r\n");
        long income = 0;
        long expense = 0;
        for (SummaryRow row : rows) {
            out.append(String.join(",", escape(row.label()), Money.plain(row.incomeCents()),
                    Money.plain(row.expenseCents()), Money.plain(row.netCents()))).append("\r\n");
            income += row.incomeCents();
            expense += row.expenseCents();
        }
        out.append(String.join(",", "Total", Money.plain(income), Money.plain(expense),
                Money.plain(income - expense))).append("\r\n");
        return out.toString();
    }

    /** Quotes a value if it contains a comma, quote or line break. */
    static String escape(String value) {
        if (value == null) {
            return "";
        }
        // Stop spreadsheet apps from treating text like "=SUM(...)" as a formula
        if (!value.isEmpty() && "=+@".indexOf(value.charAt(0)) >= 0) {
            value = "'" + value;
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
