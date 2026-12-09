package muntreasury.model;

import java.time.LocalDate;
import java.util.Map;

/** Money coming into the club, such as dues, held by one member. */
public class Income extends Transaction {
    public Income(LocalDate date, long amountCents, Category category, int memberId, String note) {
        super(date, amountCents, category, memberId, note);
    }

    @Override
    public TransactionType getType() {
        return TransactionType.INCOME;
    }

    @Override
    public void applyTo(Map<Integer, Long> balances) {
        balances.merge(getMemberId(), getAmountCents(), Long::sum);
    }

    @Override
    public long clubEffect() {
        return getAmountCents();
    }
}
