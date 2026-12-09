package muntreasury.logic;

import muntreasury.model.Category;
import muntreasury.model.Transaction;
import muntreasury.model.TransactionType;
import muntreasury.model.Transfer;

import java.time.LocalDate;
import java.util.Locale;
import java.util.function.IntFunction;

/** Conditions for narrowing down the transaction list. A null condition means "any". */
public class TransactionFilter {
    private Integer memberId;
    private TransactionType type;
    private Category category;
    private LocalDate from;
    private LocalDate to;
    private Long minCents;
    private Long maxCents;
    private String text;
    private boolean includeVoided;

    public TransactionFilter member(Integer memberId) {
        this.memberId = memberId;
        return this;
    }

    public TransactionFilter type(TransactionType type) {
        this.type = type;
        return this;
    }

    public TransactionFilter category(Category category) {
        this.category = category;
        return this;
    }

    public TransactionFilter from(LocalDate from) {
        this.from = from;
        return this;
    }

    public TransactionFilter to(LocalDate to) {
        this.to = to;
        return this;
    }

    public TransactionFilter minCents(Long minCents) {
        this.minCents = minCents;
        return this;
    }

    public TransactionFilter maxCents(Long maxCents) {
        this.maxCents = maxCents;
        return this;
    }

    public TransactionFilter text(String text) {
        this.text = text == null || text.isBlank() ? null : text.trim().toLowerCase(Locale.ROOT);
        return this;
    }

    public TransactionFilter includeVoided(boolean includeVoided) {
        this.includeVoided = includeVoided;
        return this;
    }

    public boolean matches(Transaction t, IntFunction<String> memberName) {
        if (t.isVoided() && !includeVoided) {
            return false;
        }
        if (memberId != null && !t.involves(memberId)) {
            return false;
        }
        if (type != null && t.getType() != type) {
            return false;
        }
        if (category != null && t.getCategory() != category) {
            return false;
        }
        if (from != null && t.getDate().isBefore(from)) {
            return false;
        }
        if (to != null && t.getDate().isAfter(to)) {
            return false;
        }
        if (minCents != null && t.getAmountCents() < minCents) {
            return false;
        }
        if (maxCents != null && t.getAmountCents() > maxCents) {
            return false;
        }
        if (text != null) {
            StringBuilder haystack = new StringBuilder()
                    .append(t.getNote()).append(' ')
                    .append(t.getCategory().getLabel()).append(' ')
                    .append(memberName.apply(t.getMemberId()));
            if (t instanceof Transfer) {
                haystack.append(' ').append(memberName.apply(((Transfer) t).getToMemberId()));
            }
            return haystack.toString().toLowerCase(Locale.ROOT).contains(text);
        }
        return true;
    }
}
