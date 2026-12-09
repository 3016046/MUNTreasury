package muntreasury.data;

import muntreasury.model.Category;
import muntreasury.model.Expense;
import muntreasury.model.HistoryEntry;
import muntreasury.model.Income;
import muntreasury.model.Member;
import muntreasury.model.SummaryRow;
import muntreasury.model.Transaction;
import muntreasury.model.TransactionType;
import muntreasury.model.Transfer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Saves and loads everything in a single SQLite database file. */
public class DatabaseManager implements AutoCloseable {
    private final Path file;
    private final Connection conn;

    public DatabaseManager(Path file) {
        this.file = file;
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            conn = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            createTables();
        } catch (SQLException | IOException e) {
            throw new DataException("Could not open the database at " + file, e);
        }
    }

    /** Where the app keeps its data: a "MUNTreasury" folder in the user's home folder. */
    public static Path defaultLocation() {
        return Path.of(System.getProperty("user.home"), "MUNTreasury", "treasury.db");
    }

    public Path getFile() {
        return file;
    }

    private void createTables() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("CREATE TABLE IF NOT EXISTS members ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT NOT NULL,"
                    + "active INTEGER NOT NULL DEFAULT 1)");
            st.execute("CREATE TABLE IF NOT EXISTS transactions ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "type TEXT NOT NULL,"
                    + "date TEXT NOT NULL,"
                    + "amount_cents INTEGER NOT NULL CHECK (amount_cents > 0),"
                    + "category TEXT NOT NULL,"
                    + "member_id INTEGER NOT NULL REFERENCES members(id),"
                    + "to_member_id INTEGER REFERENCES members(id),"
                    + "note TEXT NOT NULL DEFAULT '',"
                    + "voided INTEGER NOT NULL DEFAULT 0,"
                    + "replaces_id INTEGER REFERENCES transactions(id))");
            st.execute("CREATE TABLE IF NOT EXISTS history ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "time TEXT NOT NULL,"
                    + "action TEXT NOT NULL,"
                    + "transaction_id INTEGER,"
                    + "details TEXT NOT NULL DEFAULT '')");
        }
    }

    // ---------- Members ----------

    public List<Member> loadMembers() {
        List<Member> result = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, name, active FROM members ORDER BY id")) {
            while (rs.next()) {
                result.add(new Member(rs.getInt("id"), rs.getString("name"), rs.getInt("active") == 1));
            }
        } catch (SQLException e) {
            throw new DataException("Could not load members", e);
        }
        return result;
    }

    public Member insertMember(String name) {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO members (name, active) VALUES (?, 1)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.executeUpdate();
            return new Member(generatedId(ps), name, true);
        } catch (SQLException e) {
            throw new DataException("Could not save member", e);
        }
    }

    public void setMemberActive(int memberId, boolean active) {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE members SET active = ? WHERE id = ?")) {
            ps.setInt(1, active ? 1 : 0);
            ps.setInt(2, memberId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataException("Could not update member", e);
        }
    }

    // ---------- Transactions ----------

    /** Loads every transaction, including voided ones, oldest first. */
    public List<Transaction> loadTransactions() {
        List<Transaction> result = new ArrayList<>();
        String sql = "SELECT id, type, date, amount_cents, category, member_id, to_member_id, note, voided, replaces_id "
                + "FROM transactions ORDER BY id";
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                TransactionType type = TransactionType.valueOf(rs.getString("type"));
                LocalDate date = LocalDate.parse(rs.getString("date"));
                long amount = rs.getLong("amount_cents");
                Category category = Category.valueOf(rs.getString("category"));
                int memberId = rs.getInt("member_id");
                String note = rs.getString("note");
                Transaction t;
                switch (type) {
                    case INCOME:
                        t = new Income(date, amount, category, memberId, note);
                        break;
                    case EXPENSE:
                        t = new Expense(date, amount, category, memberId, note);
                        break;
                    default:
                        t = new Transfer(date, amount, memberId, rs.getInt("to_member_id"), note);
                }
                t.setId(rs.getInt("id"));
                t.setVoided(rs.getInt("voided") == 1);
                int replaces = rs.getInt("replaces_id");
                t.setReplacesId(rs.wasNull() ? null : replaces);
                result.add(t);
            }
        } catch (SQLException e) {
            throw new DataException("Could not load transactions", e);
        }
        return result;
    }

    /** Saves a new transaction and gives it its id. */
    public void insertTransaction(Transaction t) {
        String sql = "INSERT INTO transactions (type, date, amount_cents, category, member_id, to_member_id, note, voided, replaces_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, t.getType().name());
            ps.setString(2, t.getDate().toString());
            ps.setLong(3, t.getAmountCents());
            ps.setString(4, t.getCategory().name());
            ps.setInt(5, t.getMemberId());
            if (t instanceof Transfer) {
                ps.setInt(6, ((Transfer) t).getToMemberId());
            } else {
                ps.setNull(6, Types.INTEGER);
            }
            ps.setString(7, t.getNote());
            if (t.getReplacesId() != null) {
                ps.setInt(8, t.getReplacesId());
            } else {
                ps.setNull(8, Types.INTEGER);
            }
            ps.executeUpdate();
            t.setId(generatedId(ps));
        } catch (SQLException e) {
            throw new DataException("Could not save transaction", e);
        }
    }

    public void markVoided(int transactionId) {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE transactions SET voided = 1 WHERE id = ?")) {
            ps.setInt(1, transactionId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataException("Could not void transaction", e);
        }
    }

    // ---------- History ----------

    public void logHistory(String action, Integer transactionId, String details) {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO history (time, action, transaction_id, details) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString());
            ps.setString(2, action);
            if (transactionId != null) {
                ps.setInt(3, transactionId);
            } else {
                ps.setNull(3, Types.INTEGER);
            }
            ps.setString(4, details);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataException("Could not write history", e);
        }
    }

    /** All history entries, newest first. */
    public List<HistoryEntry> loadHistory() {
        List<HistoryEntry> result = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT id, time, action, transaction_id, details FROM history ORDER BY id DESC")) {
            while (rs.next()) {
                int txId = rs.getInt("transaction_id");
                Integer tx = rs.wasNull() ? null : txId;
                result.add(new HistoryEntry(rs.getInt("id"), LocalDateTime.parse(rs.getString("time")),
                        rs.getString("action"), tx, rs.getString("details")));
            }
        } catch (SQLException e) {
            throw new DataException("Could not load history", e);
        }
        return result;
    }

    // ---------- Reports (SUM and GROUP BY) ----------

    /** Income and expense totals for each category, ignoring voided transactions and transfers. */
    public List<SummaryRow> summaryByCategory() {
        String sql = "SELECT category,"
                + " SUM(CASE WHEN type = 'INCOME' THEN amount_cents ELSE 0 END) AS income,"
                + " SUM(CASE WHEN type = 'EXPENSE' THEN amount_cents ELSE 0 END) AS expense"
                + " FROM transactions WHERE voided = 0 AND type <> 'TRANSFER'"
                + " GROUP BY category ORDER BY expense DESC, income DESC";
        List<SummaryRow> result = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                String label = Category.valueOf(rs.getString("category")).getLabel();
                result.add(new SummaryRow(label, rs.getLong("income"), rs.getLong("expense")));
            }
        } catch (SQLException e) {
            throw new DataException("Could not build category report", e);
        }
        return result;
    }

    /** Income and expense totals for each month (YYYY-MM), oldest first. */
    public List<SummaryRow> summaryByMonth() {
        String sql = "SELECT substr(date, 1, 7) AS month,"
                + " SUM(CASE WHEN type = 'INCOME' THEN amount_cents ELSE 0 END) AS income,"
                + " SUM(CASE WHEN type = 'EXPENSE' THEN amount_cents ELSE 0 END) AS expense"
                + " FROM transactions WHERE voided = 0 AND type <> 'TRANSFER'"
                + " GROUP BY month ORDER BY month";
        List<SummaryRow> result = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                result.add(new SummaryRow(rs.getString("month"), rs.getLong("income"), rs.getLong("expense")));
            }
        } catch (SQLException e) {
            throw new DataException("Could not build monthly report", e);
        }
        return result;
    }

    // ---------- Helpers ----------

    /** Runs several writes as one unit: either all of them are saved or none are. */
    public void inTransaction(Runnable work) {
        try {
            conn.setAutoCommit(false);
            try {
                work.run();
                conn.commit();
            } catch (RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DataException("Could not save changes", e);
        }
    }

    private static int generatedId(PreparedStatement ps) throws SQLException {
        try (ResultSet keys = ps.getGeneratedKeys()) {
            if (!keys.next()) {
                throw new SQLException("No id was generated");
            }
            return keys.getInt(1);
        }
    }

    @Override
    public void close() {
        try {
            conn.close();
        } catch (SQLException e) {
            throw new DataException("Could not close the database", e);
        }
    }
}
