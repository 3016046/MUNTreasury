package muntreasury.model;

import java.time.LocalDate;
import java.util.Map;

/** Money the club spent, paid out of one member's holdings. */
public class Expense extends Transaction {
    public Expense(LocalDate date, long amountCents, Category category, int memberId, String note) {
        super(date, amountCents, category, memberId, note);
    }

    @Override
    public TransactionType getType() {
        return TransactionType.EXPENSE;
    }

    @Override
    public void applyTo(Map<Integer, Long> balances) {
        balances.merge(getMemberId(), -getAmountCents(), Long::sum);
    }

    @Override
    public long clubEffect() {
        return -getAmountCents();
    }
}
