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
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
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
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Saves and loads everything with SQL over JDBC.
 * Works with PostgreSQL (the shared online database) and SQLite (a local file, for development and tests).
 */
public class DatabaseManager implements AutoCloseable {
    private final String jdbcUrl;
    private final Properties credentials;
    private final boolean postgres;
    private final String description;
    private Connection conn;

    private DatabaseManager(String jdbcUrl, Properties credentials, String description) {
        this.jdbcUrl = jdbcUrl;
        this.credentials = credentials;
        this.postgres = jdbcUrl.startsWith("jdbc:postgresql:");
        this.description = description;
        try {
            createTables();
        } catch (SQLException e) {
            throw new DataException("Could not open the database (" + description + ")", e);
        }
    }

    /** Opens (or creates) a local SQLite database file. */
    public static DatabaseManager sqlite(Path file) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            throw new DataException("Could not create the folder for " + file, e);
        }
        return new DatabaseManager("jdbc:sqlite:" + file.toAbsolutePath(), new Properties(), file.toString());
    }

    /**
     * Connects to PostgreSQL. Accepts the "postgresql://user:password@host/dbname?sslmode=require"
     * form that hosting sites such as Neon give you, or a plain "jdbc:postgresql://..." URL.
     */
    public static DatabaseManager postgres(String url) {
        if (!url.startsWith("postgresql://") && !url.startsWith("postgres://") && !url.startsWith("jdbc:postgresql:")) {
            throw new DataException("DATABASE_URL should be a PostgreSQL address starting with postgresql:// "
                    + "(copy it from Neon's Connect button), but it starts with \""
                    + url.substring(0, Math.min(url.length(), 12)) + "\"", null);
        }
        if (url.startsWith("jdbc:")) {
            return new DatabaseManager(url, new Properties(), "PostgreSQL");
        }
        URI uri = URI.create(url);
        Properties props = new Properties();
        String userInfo = uri.getRawUserInfo();
        if (userInfo != null) {
            int colon = userInfo.indexOf(':');
            String user = colon >= 0 ? userInfo.substring(0, colon) : userInfo;
            props.setProperty("user", URLDecoder.decode(user, StandardCharsets.UTF_8));
            if (colon >= 0) {
                props.setProperty("password", URLDecoder.decode(userInfo.substring(colon + 1), StandardCharsets.UTF_8));
            }
        }
        String port = uri.getPort() > 0 ? ":" + uri.getPort() : "";
        String query = uri.getRawQuery();
        if (query != null) {
            // The JDBC driver doesn't understand this libpq-only option, so leave it out
            query = query.replaceAll("(^|&)channel_binding=[^&]*", "").replaceAll("^&", "");
        }
        String jdbc = "jdbc:postgresql://" + uri.getHost() + port + uri.getRawPath()
                + (query == null || query.isEmpty() ? "" : "?" + query);
        return new DatabaseManager(jdbc, props, "PostgreSQL at " + uri.getHost());
    }

    public String getDescription() {
        return description;
    }

    /** Returns an open connection, reconnecting if the old one was closed (online databases drop idle ones). */
    private Connection connection() throws SQLException {
        if (conn == null || !conn.isValid(5)) {
            if (conn != null) {
                try {
                    conn.close();
                } catch (SQLException ignored) {
                    // it was already broken
                }
            }
            conn = DriverManager.getConnection(jdbcUrl, credentials);
            if (!postgres) {
                try (Statement st = conn.createStatement()) {
                    st.execute("PRAGMA foreign_keys = ON");
                }
            }
        }
        return conn;
    }

    private void createTables() throws SQLException {
        // The only difference between the two databases: how an auto-numbered id column is written
        String id = postgres ? "id BIGSERIAL PRIMARY KEY" : "id INTEGER PRIMARY KEY AUTOINCREMENT";
        try (Statement st = connection().createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS members ("
                    + id + ","
                    + "name TEXT NOT NULL,"
                    + "active INTEGER NOT NULL DEFAULT 1)");
            st.execute("CREATE TABLE IF NOT EXISTS transactions ("
                    + id + ","
                    + "type TEXT NOT NULL,"
                    + "tx_date TEXT NOT NULL,"
                    + "amount_cents BIGINT NOT NULL CHECK (amount_cents > 0),"
                    + "category TEXT NOT NULL,"
                    + "member_id BIGINT NOT NULL REFERENCES members(id),"
                    + "to_member_id BIGINT REFERENCES members(id),"
                    + "note TEXT NOT NULL DEFAULT '',"
                    + "voided INTEGER NOT NULL DEFAULT 0,"
                    + "replaces_id BIGINT REFERENCES transactions(id))");
            st.execute("CREATE TABLE IF NOT EXISTS history ("
                    + id + ","
                    + "logged_at TEXT NOT NULL,"
                    + "actor TEXT NOT NULL DEFAULT '',"
                    + "action TEXT NOT NULL,"
                    + "transaction_id BIGINT,"
                    + "details TEXT NOT NULL DEFAULT '')");
        }
    }

    // ---------- Members ----------

    public List<Member> loadMembers() {
        List<Member> result = new ArrayList<>();
        try (Statement st = connection().createStatement();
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
        try (PreparedStatement ps = prepareInsert("INSERT INTO members (name, active) VALUES (?, 1)")) {
            ps.setString(1, name);
            ps.executeUpdate();
            return new Member(generatedId(ps), name, true);
        } catch (SQLException e) {
            throw new DataException("Could not save member", e);
        }
    }

    public void setMemberActive(int memberId, boolean active) {
        try (PreparedStatement ps = connection().prepareStatement("UPDATE members SET active = ? WHERE id = ?")) {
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
        String sql = "SELECT id, type, tx_date, amount_cents, category, member_id, to_member_id, note, voided, replaces_id "
                + "FROM transactions ORDER BY id";
        try (Statement st = connection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                TransactionType type = TransactionType.valueOf(rs.getString("type"));
                LocalDate date = LocalDate.parse(rs.getString("tx_date"));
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
        String sql = "INSERT INTO transactions (type, tx_date, amount_cents, category, member_id, to_member_id, note, voided, replaces_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)";
        try (PreparedStatement ps = prepareInsert(sql)) {
            ps.setString(1, t.getType().name());
            ps.setString(2, t.getDate().toString());
            ps.setLong(3, t.getAmountCents());
            ps.setString(4, t.getCategory().name());
            ps.setInt(5, t.getMemberId());
            if (t instanceof Transfer) {
                ps.setInt(6, ((Transfer) t).getToMemberId());
            } else {
                ps.setNull(6, Types.BIGINT);
            }
            ps.setString(7, t.getNote());
            if (t.getReplacesId() != null) {
                ps.setInt(8, t.getReplacesId());
            } else {
                ps.setNull(8, Types.BIGINT);
            }
            ps.executeUpdate();
            t.setId(generatedId(ps));
        } catch (SQLException e) {
            throw new DataException("Could not save transaction", e);
        }
    }

    public void markVoided(int transactionId) {
        try (PreparedStatement ps = connection().prepareStatement("UPDATE transactions SET voided = 1 WHERE id = ?")) {
            ps.setInt(1, transactionId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataException("Could not void transaction", e);
        }
    }

    // ---------- History ----------

    /**
     * Adds a line to the edit history.
     *
     * @param actor the name of the person who made the change
     */
    public void logHistory(String actor, String action, Integer transactionId, String details) {
        try (PreparedStatement ps = connection().prepareStatement(
                "INSERT INTO history (logged_at, actor, action, transaction_id, details) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).toString());
            ps.setString(2, actor == null ? "" : actor);
            ps.setString(3, action);
            if (transactionId != null) {
                ps.setInt(4, transactionId);
            } else {
                ps.setNull(4, Types.BIGINT);
            }
            ps.setString(5, details);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataException("Could not write history", e);
        }
    }

    /** All history entries, newest first. Times are in UTC. */
    public List<HistoryEntry> loadHistory() {
        List<HistoryEntry> result = new ArrayList<>();
        try (Statement st = connection().createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT id, logged_at, actor, action, transaction_id, details FROM history ORDER BY id DESC")) {
            while (rs.next()) {
                int txId = rs.getInt("transaction_id");
                Integer tx = rs.wasNull() ? null : txId;
                result.add(new HistoryEntry(rs.getInt("id"), LocalDateTime.parse(rs.getString("logged_at")),
                        rs.getString("actor"), rs.getString("action"), tx, rs.getString("details")));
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
        try (Statement st = connection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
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
        String sql = "SELECT substr(tx_date, 1, 7) AS month,"
                + " SUM(CASE WHEN type = 'INCOME' THEN amount_cents ELSE 0 END) AS income,"
                + " SUM(CASE WHEN type = 'EXPENSE' THEN amount_cents ELSE 0 END) AS expense"
                + " FROM transactions WHERE voided = 0 AND type <> 'TRANSFER'"
                + " GROUP BY substr(tx_date, 1, 7) ORDER BY month";
        List<SummaryRow> result = new ArrayList<>();
        try (Statement st = connection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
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
            Connection c = connection();
            c.setAutoCommit(false);
            try {
                work.run();
                c.commit();
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DataException("Could not save changes", e);
        }
    }

    private PreparedStatement prepareInsert(String sql) throws SQLException {
        return postgres
                ? connection().prepareStatement(sql, new String[]{"id"})
                : connection().prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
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
            if (conn != null) {
                conn.close();
            }
        } catch (SQLException e) {
            throw new DataException("Could not close the database", e);
        }
    }
}
