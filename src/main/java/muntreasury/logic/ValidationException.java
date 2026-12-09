package muntreasury.logic;

/** Thrown when input breaks a rule, such as a zero or negative amount. */
public class ValidationException extends LedgerException {
    public ValidationException(String message) {
        super(message);
    }
}
