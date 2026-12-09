package muntreasury.data;

/** Thrown when the database cannot be read or written. */
public class DataException extends RuntimeException {
    public DataException(String message, Throwable cause) {
        super(message, cause);
    }
}
