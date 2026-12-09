package muntreasury.model;

import java.math.BigDecimal;

/**
 * Converts between text like "12.50" and whole cents (1250).
 * All amounts are stored as long cents so there are no floating-point rounding errors.
 */
public final class Money {
    private Money() {
    }

    /**
     * Parses a dollar amount such as "12", "12.5", "$1,234.56".
     *
     * @throws IllegalArgumentException if the text is not a valid amount with at most 2 decimals
     */
    public static long parse(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Enter an amount.");
        }
        String cleaned = text.trim().replace("$", "").replace(",", "");
        try {
            BigDecimal value = new BigDecimal(cleaned);
            if (value.stripTrailingZeros().scale() > 2) {
                throw new IllegalArgumentException("Amounts can have at most 2 decimal places.");
            }
            return value.movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException("\"" + text.trim() + "\" is not a valid amount.");
        }
    }

    /** Formats cents as "$1,234.56" (or "-$5.00"). */
    public static String format(long cents) {
        long abs = Math.abs(cents);
        return String.format("%s$%,d.%02d", cents < 0 ? "-" : "", abs / 100, abs % 100);
    }

    /** Formats cents as a plain number "1234.56", for CSV files. */
    public static String plain(long cents) {
        long abs = Math.abs(cents);
        return String.format("%s%d.%02d", cents < 0 ? "-" : "", abs / 100, abs % 100);
    }
}
