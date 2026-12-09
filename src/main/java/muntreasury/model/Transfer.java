package muntreasury.model;

import java.time.LocalDate;
import java.util.Map;

/** Club money handed from one member to another. The club total does not change. */
public class Transfer extends Transaction {
    private final int toMemberId;

    public Transfer(LocalDate date, long amountCents, int fromMemberId, int toMemberId, String note) {
        super(date, amountCents, Category.TRANSFER, fromMemberId, note);
        this.toMemberId = toMemberId;
    }

    @Override
    public TransactionType getType() {
        return TransactionType.TRANSFER;
    }

    public int getFromMemberId() {
        return getMemberId();
    }

    public int getToMemberId() {
        return toMemberId;
    }

    @Override
    public void applyTo(Map<Integer, Long> balances) {
        balances.merge(getFromMemberId(), -getAmountCents(), Long::sum);
        balances.merge(toMemberId, getAmountCents(), Long::sum);
    }

    @Override
    public boolean involves(int memberId) {
        return super.involves(memberId) || toMemberId == memberId;
    }

    @Override
    public long clubEffect() {
        return 0;
    }
}
