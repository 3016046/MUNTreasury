package muntreasury.model;

import java.time.LocalDateTime;

/** One line of the edit history: what changed, when. */
public record HistoryEntry(int id, LocalDateTime time, String action, Integer transactionId, String details) {
}
