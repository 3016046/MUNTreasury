package muntreasury.model;

import java.time.LocalDateTime;

/** One line of the edit history: who changed what, and when (time in UTC). */
public record HistoryEntry(int id, LocalDateTime time, String actor, String action, Integer transactionId,
                           String details) {
}
