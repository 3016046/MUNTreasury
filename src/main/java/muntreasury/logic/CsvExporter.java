package muntreasury.logic;

import muntreasury.model.Money;
import muntreasury.model.SummaryRow;
import muntreasury.model.Transaction;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Writes transactions and reports as CSV files that open in Excel or Google Sheets. */
public final class CsvExporter {
    private CsvExporter() {
    }

    public static void writeTransactions(Path file, List<Transaction> transactions, Ledger ledger) throws IOException {
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8))) {
            out.println("ID,Date,Type,Category,Member(s),Amount,Note,Status");
            for (Transaction t : transactions) {
                out.println(String.join(",",
                        String.valueOf(t.getId()),
                        t.getDate().toString(),
                        t.getType().getLabel(),
                        escape(t.getCategory().getLabel()),
                        escape(ledger.describeMembers(t)),
                        Money.plain(t.getAmountCents()),
                        escape(t.getNote()),
                        escape(ledger.statusOf(t))));
            }
        }
    }

    public static void writeSummary(Path file, String labelHeader, List<SummaryRow> rows) throws IOException {
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8))) {
            out.println(escape(labelHeader) + ",Income,Expenses,Net");
            long income = 0;
            long expense = 0;
            for (SummaryRow row : rows) {
                out.println(String.join(",", escape(row.label()), Money.plain(row.incomeCents()),
                        Money.plain(row.expenseCents()), Money.plain(row.netCents())));
                income += row.incomeCents();
                expense += row.expenseCents();
            }
            out.println(String.join(",", "Total", Money.plain(income), Money.plain(expense),
                    Money.plain(income - expense)));
        }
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
