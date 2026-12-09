package muntreasury.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;
import io.javalin.http.HttpResponseException;
import io.javalin.http.staticfiles.Location;
import muntreasury.data.DataException;
import muntreasury.logic.CsvExporter;
import muntreasury.logic.Ledger;
import muntreasury.logic.LedgerException;
import muntreasury.logic.SortOrder;
import muntreasury.logic.TransactionFilter;
import muntreasury.logic.ValidationException;
import muntreasury.model.Category;
import muntreasury.model.Expense;
import muntreasury.model.HistoryEntry;
import muntreasury.model.Income;
import muntreasury.model.Member;
import muntreasury.model.Money;
import muntreasury.model.SummaryRow;
import muntreasury.model.Transaction;
import muntreasury.model.TransactionType;
import muntreasury.model.Transfer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The web server: serves the pages in src/main/resources/public and a JSON API that the pages call.
 * Viewers may only use GET requests; anything that changes the books needs the editor password.
 */
public class WebServer {
    private static final Logger LOG = LoggerFactory.getLogger(WebServer.class);
    private static final String COOKIE = "munt_session";
    private static final Set<String> OPEN_PATHS = Set.of("/api/login", "/api/logout");
    private static final int MAX_NAME = 40;

    private final Ledger ledger;
    private final Auth auth;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public WebServer(Ledger ledger, Auth auth) {
        this.ledger = ledger;
        this.auth = auth;
    }

    /** An error to send back to the browser with a specific HTTP status code. */
    static class HttpError extends RuntimeException {
        final int status;

        HttpError(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    // Shapes of the JSON the pages send
    record LoginBody(String password, String name) {
    }

    record TxBody(String type, String date, String amount, String category, Integer memberId,
                  Integer toMemberId, String note, String reason) {
    }

    record ReasonBody(String reason) {
    }

    record NameBody(String name) {
    }

    public Javalin create() {
        Javalin app = Javalin.create(config -> {
            config.showJavalinBanner = false;
            config.http.maxRequestSize = 64_000L;
            config.staticFiles.add(files -> {
                files.directory = "/public";
                files.location = Location.CLASSPATH;
                files.headers = Map.of("Cache-Control", "no-cache");
            });
        });

        app.before(this::securityHeaders);
        app.before("/api/*", this::checkAccess);

        app.get("/health", ctx -> ctx.result("ok"));
        app.post("/api/login", this::login);
        app.post("/api/logout", this::logout);
        app.get("/api/session", ctx -> json(ctx, sessionJson(session(ctx))));
        app.get("/api/meta", this::meta);
        app.get("/api/summary", this::summary);
        app.get("/api/transactions", ctx -> json(ctx, transactionList(ctx)));
        app.post("/api/transactions", this::addTransaction);
        app.put("/api/transactions/{id}", this::editTransaction);
        app.post("/api/transactions/{id}/void", this::voidTransaction);
        app.post("/api/members", this::addMember);
        app.delete("/api/members/{id}", this::removeMember);
        app.get("/api/reports", ctx -> json(ctx, report(ctx.queryParam("group"))));
        app.get("/api/history", this::history);
        app.get("/api/export/transactions.csv", this::exportTransactions);
        app.get("/api/export/summary.csv", this::exportSummary);

        app.exception(HttpError.class, (e, ctx) -> error(ctx, e.status, e.getMessage()));
        app.exception(LedgerException.class, (e, ctx) -> error(ctx, 400, e.getMessage()));
        app.exception(IllegalArgumentException.class, (e, ctx) -> error(ctx, 400, e.getMessage()));
        app.exception(HttpResponseException.class, (e, ctx) -> error(ctx, e.getStatus(), e.getMessage()));
        app.exception(DataException.class, (e, ctx) -> {
            LOG.error("Database problem", e);
            error(ctx, 503, "The database isn't responding right now. Please try again in a moment.");
        });
        app.exception(Exception.class, (e, ctx) -> {
            LOG.error("Unexpected error on " + ctx.method() + " " + ctx.path(), e);
            error(ctx, 500, "Something went wrong on the server.");
        });
        return app;
    }

    // ---------- Security ----------

    private void securityHeaders(Context ctx) {
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.header("X-Frame-Options", "DENY");
        ctx.header("Referrer-Policy", "same-origin");
        ctx.header("Content-Security-Policy",
                "default-src 'self'; img-src 'self' data:; object-src 'none'; frame-ancestors 'none'; base-uri 'none'");
    }

    private void checkAccess(Context ctx) {
        if (OPEN_PATHS.contains(ctx.path())) {
            return;
        }
        Session session = auth.readToken(ctx.cookie(COOKIE));
        if (session == null) {
            throw new HttpError(401, "Please log in.");
        }
        ctx.attribute("session", session);
        if (ctx.method() != HandlerType.GET) {
            if (!session.canEdit()) {
                throw new HttpError(403, "You're logged in with the viewer password, which can only look. "
                        + "Log in with the editor password to make changes.");
            }
            checkSameOrigin(ctx);
        }
    }

    /** Refuses changes sent from another website (a cross-site request forgery). */
    private static void checkSameOrigin(Context ctx) {
        String origin = ctx.header("Origin");
        if (origin == null) {
            return;
        }
        String host = ctx.header("Host");
        String originAuthority;
        try {
            originAuthority = URI.create(origin).getRawAuthority();
        } catch (IllegalArgumentException e) {
            originAuthority = null;
        }
        if (host == null || !host.equalsIgnoreCase(originAuthority)) {
            throw new HttpError(403, "Request blocked: it came from another website.");
        }
    }

    private static Session session(Context ctx) {
        return ctx.attribute("session");
    }

    private static String actor(Context ctx) {
        return session(ctx).name();
    }

    /** The visitor's address. Render puts the real one last in X-Forwarded-For. */
    private static String clientIp(Context ctx) {
        String forwarded = ctx.header("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] parts = forwarded.split(",");
            return parts[parts.length - 1].trim();
        }
        return ctx.ip();
    }

    private static boolean isHttps(Context ctx) {
        return "https".equalsIgnoreCase(ctx.header("X-Forwarded-Proto")) || "https".equalsIgnoreCase(ctx.scheme());
    }

    private static void setCookie(Context ctx, String value, long maxAgeSeconds) {
        ctx.header("Set-Cookie", COOKIE + "=" + value + "; Path=/; Max-Age=" + maxAgeSeconds
                + "; HttpOnly; SameSite=Strict" + (isHttps(ctx) ? "; Secure" : ""));
    }

    // ---------- Login ----------

    private void login(Context ctx) throws Exception {
        LoginBody body = body(ctx, LoginBody.class);
        Role role;
        try {
            role = auth.checkPassword(body.password(), clientIp(ctx));
        } catch (Auth.TooManyAttemptsException e) {
            throw new HttpError(429, e.getMessage());
        }
        if (role == null) {
            throw new HttpError(401, "That password isn't right.");
        }
        String name = body.name() == null ? "" : body.name().trim().replaceAll("\\s+", " ");
        if (name.length() > MAX_NAME) {
            throw new ValidationException("Please use a shorter name (at most " + MAX_NAME + " characters).");
        }
        if (name.isEmpty()) {
            if (role == Role.EDITOR) {
                throw new ValidationException("Enter your name, so the edit history shows who made each change.");
            }
            name = "Viewer";
        }
        Session session = new Session(role, name);
        setCookie(ctx, auth.issueToken(session), Auth.SESSION_LENGTH.toSeconds());
        json(ctx, sessionJson(session));
    }

    private void logout(Context ctx) {
        setCookie(ctx, "", 0);
        json(ctx, Map.of("ok", true));
    }

    private static Map<String, Object> sessionJson(Session s) {
        return Map.of("role", s.role().name(), "name", s.name(), "canEdit", s.canEdit());
    }

    // ---------- Reading ----------

    private void meta(Context ctx) {
        List<Map<String, Object>> categories = new ArrayList<>();
        for (Category c : Category.values()) {
            categories.add(Map.of("id", c.name(), "label", c.getLabel(),
                    "income", c.appliesTo(TransactionType.INCOME),
                    "expense", c.appliesTo(TransactionType.EXPENSE),
                    "transfer", c.appliesTo(TransactionType.TRANSFER)));
        }
        List<Map<String, Object>> sorts = new ArrayList<>();
        for (SortOrder o : SortOrder.values()) {
            sorts.add(Map.of("id", o.name(), "label", o.toString()));
        }
        json(ctx, Map.of("categories", categories, "sortOrders", sorts));
    }

    private void summary(Context ctx) {
        List<Map<String, Object>> members = new ArrayList<>();
        for (Member m : ledger.getActiveMembers()) {
            members.add(Map.of("id", m.getId(), "name", m.getName(), "balanceCents", ledger.getBalance(m.getId())));
        }
        json(ctx, Map.of("clubTotalCents", ledger.getClubTotal(), "members", members));
    }

    private List<Transaction> filtered(Context ctx) throws ValidationException {
        TransactionFilter filter = new TransactionFilter()
                .member(intParam(ctx, "member"))
                .type(enumParam(ctx, "type", TransactionType.class))
                .category(enumParam(ctx, "category", Category.class))
                .from(dateParam(ctx, "from"))
                .to(dateParam(ctx, "to"))
                .minCents(moneyParam(ctx, "min"))
                .maxCents(moneyParam(ctx, "max"))
                .text(ctx.queryParam("q"))
                .includeVoided("true".equals(ctx.queryParam("voided")));
        SortOrder sort = enumParam(ctx, "sort", SortOrder.class);
        return ledger.filter(filter, sort == null ? SortOrder.NEWEST : sort);
    }

    private List<Map<String, Object>> transactionList(Context ctx) throws ValidationException {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Transaction t : filtered(ctx)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.getId());
            row.put("date", t.getDate().toString());
            row.put("type", t.getType().name());
            row.put("typeLabel", t.getType().getLabel());
            row.put("category", t.getCategory().name());
            row.put("categoryLabel", t.getCategory().getLabel());
            row.put("memberId", t.getMemberId());
            row.put("toMemberId", t instanceof Transfer ? ((Transfer) t).getToMemberId() : null);
            row.put("members", ledger.describeMembers(t));
            row.put("amountCents", t.getAmountCents());
            row.put("note", t.getNote());
            row.put("status", ledger.statusOf(t));
            row.put("voided", t.isVoided());
            result.add(row);
        }
        return result;
    }

    private Map<String, Object> report(String group) {
        boolean byMonth = "month".equals(group);
        List<SummaryRow> rows = byMonth ? ledger.summaryByMonth() : ledger.summaryByCategory();
        List<Map<String, Object>> out = new ArrayList<>();
        long income = 0;
        long expense = 0;
        for (SummaryRow r : rows) {
            out.add(Map.of("label", r.label(), "incomeCents", r.incomeCents(),
                    "expenseCents", r.expenseCents(), "netCents", r.netCents()));
            income += r.incomeCents();
            expense += r.expenseCents();
        }
        return Map.of("group", byMonth ? "month" : "category", "rows", out,
                "incomeCents", income, "expenseCents", expense, "netCents", income - expense);
    }

    private void history(Context ctx) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (HistoryEntry e : ledger.getHistory()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", e.id());
            row.put("time", e.time() + "Z");
            row.put("actor", e.actor());
            row.put("action", e.action());
            row.put("transactionId", e.transactionId());
            row.put("details", e.details());
            out.add(row);
        }
        json(ctx, out);
    }

    private void exportTransactions(Context ctx) throws ValidationException {
        csv(ctx, "transactions-" + LocalDate.now() + ".csv", CsvExporter.transactions(filtered(ctx), ledger));
    }

    private void exportSummary(Context ctx) {
        boolean byMonth = "month".equals(ctx.queryParam("group"));
        List<SummaryRow> rows = byMonth ? ledger.summaryByMonth() : ledger.summaryByCategory();
        csv(ctx, byMonth ? "summary-by-month.csv" : "summary-by-category.csv",
                CsvExporter.summary(byMonth ? "Month" : "Category", rows));
    }

    // ---------- Changing ----------

    private void addTransaction(Context ctx) throws Exception {
        Transaction t = buildTransaction(body(ctx, TxBody.class));
        ledger.record(t, actor(ctx));
        json(ctx, Map.of("id", t.getId()));
    }

    private void editTransaction(Context ctx) throws Exception {
        TxBody body = body(ctx, TxBody.class);
        Transaction t = buildTransaction(body);
        ledger.edit(pathId(ctx), t, body.reason(), actor(ctx));
        json(ctx, Map.of("id", t.getId()));
    }

    private void voidTransaction(Context ctx) throws Exception {
        ReasonBody body = body(ctx, ReasonBody.class);
        ledger.voidTransaction(pathId(ctx), body.reason(), actor(ctx));
        json(ctx, Map.of("ok", true));
    }

    private void addMember(Context ctx) throws Exception {
        Member m = ledger.addMember(body(ctx, NameBody.class).name(), actor(ctx));
        json(ctx, Map.of("id", m.getId(), "name", m.getName()));
    }

    private void removeMember(Context ctx) throws Exception {
        ledger.removeMember(pathId(ctx), actor(ctx));
        json(ctx, Map.of("ok", true));
    }

    private static Transaction buildTransaction(TxBody b) throws ValidationException {
        TransactionType type = parseEnum(b.type(), TransactionType.class, "type");
        if (type == null) {
            throw new ValidationException("Choose income, expense or transfer.");
        }
        LocalDate date = parseDate(b.date());
        if (date == null) {
            throw new ValidationException("Enter a date.");
        }
        long cents = Money.parse(b.amount());
        if (b.memberId() == null) {
            throw new ValidationException("Choose a member.");
        }
        String note = b.note() == null ? "" : b.note();
        if (type == TransactionType.TRANSFER) {
            if (b.toMemberId() == null) {
                throw new ValidationException("Choose who receives the money.");
            }
            return new Transfer(date, cents, b.memberId(), b.toMemberId(), note);
        }
        Category category = parseEnum(b.category(), Category.class, "category");
        if (category == null) {
            throw new ValidationException("Choose a category.");
        }
        return type == TransactionType.INCOME
                ? new Income(date, cents, category, b.memberId(), note)
                : new Expense(date, cents, category, b.memberId(), note);
    }

    // ---------- Helpers ----------

    private <T> T body(Context ctx, Class<T> type) throws ValidationException {
        try {
            T value = mapper.readValue(ctx.body(), type);
            if (value == null) {
                throw new ValidationException("The request was empty.");
            }
            return value;
        } catch (JsonProcessingException e) {
            throw new ValidationException("The request couldn't be read.");
        }
    }

    private void json(Context ctx, Object value) {
        try {
            ctx.contentType("application/json").result(mapper.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void error(Context ctx, int status, String message) {
        ctx.status(status);
        json(ctx, Map.of("error", message == null ? "Error" : message));
    }

    private static void csv(Context ctx, String filename, String content) {
        ctx.contentType("text/csv; charset=utf-8");
        ctx.header("Content-Disposition", "attachment; filename=\"" + filename + "\"");
        // The invisible "byte order mark" at the start tells Excel the file is UTF-8
        ctx.result("﻿" + content);
    }

    private static int pathId(Context ctx) throws ValidationException {
        try {
            return Integer.parseInt(ctx.pathParam("id"));
        } catch (NumberFormatException e) {
            throw new ValidationException("Invalid id.");
        }
    }

    private static Integer intParam(Context ctx, String name) throws ValidationException {
        String v = ctx.queryParam(name);
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new ValidationException("Invalid " + name + ".");
        }
    }

    private static LocalDate dateParam(Context ctx, String name) throws ValidationException {
        return parseDate(ctx.queryParam(name));
    }

    private static Long moneyParam(Context ctx, String name) {
        String v = ctx.queryParam(name);
        return v == null || v.isBlank() ? null : Money.parse(v);
    }

    private static <E extends Enum<E>> E enumParam(Context ctx, String name, Class<E> type) throws ValidationException {
        return parseEnum(ctx.queryParam(name), type, name);
    }

    private static LocalDate parseDate(String v) throws ValidationException {
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(v.trim());
        } catch (DateTimeParseException e) {
            throw new ValidationException("Write dates as YYYY-MM-DD.");
        }
    }

    private static <E extends Enum<E>> E parseEnum(String v, Class<E> type, String name) throws ValidationException {
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, v.trim());
        } catch (IllegalArgumentException e) {
            throw new ValidationException("Invalid " + name + ".");
        }
    }
}
