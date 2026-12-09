package muntreasury.logic;

/** Base class for problems the user can fix, such as a bad amount or not enough money. */
public class LedgerException extends Exception {
    public LedgerException(String message) {
        super(message);
    }
}
