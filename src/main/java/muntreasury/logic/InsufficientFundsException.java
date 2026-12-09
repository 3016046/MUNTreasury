package muntreasury.logic;

import muntreasury.model.Member;

/** Thrown when a member would spend or hand over more money than they hold. */
public class InsufficientFundsException extends LedgerException {
    private final Member member;
    private final long shortfallCents;

    public InsufficientFundsException(String message, Member member, long shortfallCents) {
        super(message);
        this.member = member;
        this.shortfallCents = shortfallCents;
    }

    public Member getMember() {
        return member;
    }

    /** How many cents the member is short by. */
    public long getShortfallCents() {
        return shortfallCents;
    }
}
