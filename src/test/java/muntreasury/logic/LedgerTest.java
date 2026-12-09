package muntreasury.logic;

import muntreasury.data.DatabaseManager;
import muntreasury.model.Category;
import muntreasury.model.Expense;
import muntreasury.model.Income;
import muntreasury.model.Member;
import muntreasury.model.SummaryRow;
import muntreasury.model.Transaction;
import muntreasury.model.TransactionType;
import muntreasury.model.Transfer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests the balance and validation rules. Runs on SQLite; PostgresLedgerTest runs the same tests on PostgreSQL. */
class LedgerTest {
    private static final LocalDate DAY = LocalDate.of(2026, 9, 15);
    private static final String A = "Tester";

    @TempDir
    Path tempDir;

    private DatabaseManager db;
    private Ledger ledger;
    private Member alex;
    private Member sam;

    /** Opens the database the tests use. Called again in dataSurvivesRestart to reopen the same one. */
    protected DatabaseManager openDatabase() {
        return DatabaseManager.sqlite(tempDir.resolve("test.db"));
    }

    @BeforeEach
    void setUp() throws Exception {
        db = openDatabase();
        ledger = new Ledger(db);
        alex = ledger.addMember("Alex", A);
        sam = ledger.addMember("Sam", A);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private Income dues(Member m, long cents) {
        return new Income(DAY, cents, Category.DUES, m.getId(), "dues");
    }

    @Test
    void incomeIncreasesBalanceAndClubTotal() throws Exception {
        ledger.record(dues(alex, 5000), A);
        assertEquals(5000, ledger.getBalance(alex.getId()));
        assertEquals(0, ledger.getBalance(sam.getId()));
        assertEquals(5000, ledger.getClubTotal());
    }

    @Test
    void expenseDecreasesBalance() throws Exception {
        ledger.record(dues(alex, 5000), A);
        ledger.record(new Expense(DAY, 1250, Category.FOOD, alex.getId(), "pizza"), A);
        assertEquals(3750, ledger.getBalance(alex.getId()));
        assertEquals(3750, ledger.getClubTotal());
    }

    @Test
    void cannotSpendMoreThanMemberHolds() throws Exception {
        ledger.record(dues(alex, 1000), A);
        InsufficientFundsException e = assertThrows(InsufficientFundsException.class,
                () -> ledger.record(new Expense(DAY, 1001, Category.FOOD, alex.getId(), ""), A));
        assertEquals(1, e.getShortfallCents());
        assertEquals(1000, ledger.getBalance(alex.getId()));
        assertEquals(1, ledger.getAllTransactions().size());
    }

    @Test
    void canSpendExactlyWhatMemberHolds() throws Exception {
        ledger.record(dues(alex, 1000), A);
        ledger.record(new Expense(DAY, 1000, Category.FOOD, alex.getId(), ""), A);
        assertEquals(0, ledger.getBalance(alex.getId()));
    }

    @Test
    void transferMovesMoneyButKeepsClubTotal() throws Exception {
        ledger.record(dues(alex, 3000), A);
        ledger.record(new Transfer(DAY, 1000, alex.getId(), sam.getId(), "handover"), A);
        assertEquals(2000, ledger.getBalance(alex.getId()));
        assertEquals(1000, ledger.getBalance(sam.getId()));
        assertEquals(3000, ledger.getClubTotal());
    }

    @Test
    void cannotTransferMoreThanHeld() {
        assertThrows(InsufficientFundsException.class,
                () -> ledger.record(new Transfer(DAY, 1, alex.getId(), sam.getId(), ""), A));
    }

    @Test
    void cannotTransferToSelf() throws Exception {
        ledger.record(dues(alex, 1000), A);
        assertThrows(ValidationException.class,
                () -> ledger.record(new Transfer(DAY, 100, alex.getId(), alex.getId(), ""), A));
    }

    @Test
    void rejectsZeroAndNegativeAmounts() {
        assertThrows(ValidationException.class, () -> ledger.record(dues(alex, 0), A));
        assertThrows(ValidationException.class, () -> ledger.record(dues(alex, -500), A));
        assertTrue(ledger.getAllTransactions().isEmpty());
    }

    @Test
    void rejectsFutureDatesAndWrongCategory() {
        assertThrows(ValidationException.class, () -> ledger.record(
                new Income(LocalDate.now().plusDays(3), 100, Category.DUES, alex.getId(), ""), A));
        assertThrows(ValidationException.class, () -> ledger.record(
                new Income(DAY, 100, Category.FOOD, alex.getId(), ""), A));
    }

    @Test
    void voidingKeepsRecordAndRestoresBalance() throws Exception {
        ledger.record(dues(alex, 2000), A);
        Expense e = new Expense(DAY, 500, Category.SUPPLIES, alex.getId(), "placards");
        ledger.record(e, A);
        ledger.voidTransaction(e.getId(), "duplicate", A);
        assertEquals(2000, ledger.getBalance(alex.getId()));
        assertEquals(2, ledger.getAllTransactions().size());
        assertTrue(ledger.getTransaction(e.getId()).isVoided());
        assertEquals("Voided", ledger.statusOf(e));
    }

    @Test
    void cannotVoidIncomeThatWasAlreadySpent() throws Exception {
        Income in = dues(alex, 1000);
        ledger.record(in, A);
        ledger.record(new Expense(DAY, 800, Category.FOOD, alex.getId(), ""), A);
        assertThrows(InsufficientFundsException.class, () -> ledger.voidTransaction(in.getId(), "", A));
        assertFalse(ledger.getTransaction(in.getId()).isVoided());
    }

    @Test
    void editingKeepsOldVersionInHistory() throws Exception {
        Income original = dues(alex, 1000);
        ledger.record(original, A);
        Income corrected = dues(alex, 1500);
        ledger.edit(original.getId(), corrected, "typo", A);

        assertEquals(1500, ledger.getBalance(alex.getId()));
        assertEquals(2, ledger.getAllTransactions().size());
        assertTrue(original.isVoided());
        assertEquals(original.getId(), corrected.getReplacesId());
        assertEquals(corrected.getId(), ledger.findReplacement(original.getId()));
        assertEquals("Edited", ledger.getHistory().get(0).action());
        assertEquals(A, ledger.getHistory().get(0).actor());
        assertThrows(ValidationException.class, () -> ledger.edit(original.getId(), dues(alex, 1), "", A));
    }

    @Test
    void editThatWouldOverspendIsRejected() throws Exception {
        ledger.record(dues(alex, 1000), A);
        Expense e = new Expense(DAY, 400, Category.FOOD, alex.getId(), "");
        ledger.record(e, A);
        assertThrows(InsufficientFundsException.class,
                () -> ledger.edit(e.getId(), new Expense(DAY, 1200, Category.FOOD, alex.getId(), ""), "", A));
        assertEquals(600, ledger.getBalance(alex.getId()));
        assertFalse(e.isVoided());
    }

    @Test
    void memberRules() throws Exception {
        assertThrows(ValidationException.class, () -> ledger.addMember("  ", A));
        assertThrows(ValidationException.class, () -> ledger.addMember("alex", A));

        ledger.record(dues(sam, 100), A);
        assertThrows(ValidationException.class, () -> ledger.removeMember(sam.getId(), A));

        ledger.removeMember(alex.getId(), A);
        assertEquals(List.of(sam), ledger.getActiveMembers());
        assertThrows(ValidationException.class, () -> ledger.record(dues(alex, 100), A));

        Member back = ledger.addMember("Alex", A);
        assertEquals(alex.getId(), back.getId());
        assertEquals(2, ledger.getActiveMembers().size());
    }

    @Test
    void dataSurvivesRestart() throws Exception {
        ledger.record(dues(alex, 2500), A);
        ledger.record(new Transfer(DAY, 1000, alex.getId(), sam.getId(), ""), A);
        Expense e = new Expense(DAY, 300, Category.TRAVEL, sam.getId(), "bus");
        ledger.record(e, A);
        ledger.voidTransaction(e.getId(), "", A);
        db.close();

        db = openDatabase();
        Ledger reopened = new Ledger(db);
        assertEquals(1500, reopened.getBalance(alex.getId()));
        assertEquals(1000, reopened.getBalance(sam.getId()));
        assertEquals(2500, reopened.getClubTotal());
        assertEquals(3, reopened.getAllTransactions().size());
        assertTrue(reopened.getTransaction(e.getId()).isVoided());
    }

    @Test
    void filterAndSort() throws Exception {
        ledger.record(new Income(DAY.minusDays(2), 3000, Category.DUES, alex.getId(), ""), A);
        ledger.record(new Income(DAY.minusDays(1), 2000, Category.FUNDRAISING, sam.getId(), "bake sale"), A);
        ledger.record(new Expense(DAY, 500, Category.FOOD, alex.getId(), "snacks"), A);

        List<Transaction> alexOnly = ledger.filter(new TransactionFilter().member(alex.getId()), SortOrder.NEWEST);
        assertEquals(2, alexOnly.size());
        assertEquals(TransactionType.EXPENSE, alexOnly.get(0).getType());

        List<Transaction> byAmount = ledger.filter(new TransactionFilter(), SortOrder.AMOUNT_LOW);
        assertEquals(List.of(500L, 2000L, 3000L), byAmount.stream().map(Transaction::getAmountCents).toList());

        assertEquals(1, ledger.filter(new TransactionFilter().text("BAKE"), SortOrder.NEWEST).size());
        assertEquals(1, ledger.filter(new TransactionFilter().category(Category.FOOD), SortOrder.NEWEST).size());
        assertEquals(2, ledger.filter(new TransactionFilter().minCents(1000L), SortOrder.NEWEST).size());
        assertEquals(2, ledger.filter(new TransactionFilter().from(DAY.minusDays(1)), SortOrder.NEWEST).size());
    }

    @Test
    void categoryReportUsesOnlyActiveTransactions() throws Exception {
        ledger.record(dues(alex, 4000), A);
        ledger.record(new Expense(DAY, 1000, Category.FOOD, alex.getId(), ""), A);
        Expense voided = new Expense(DAY, 700, Category.FOOD, alex.getId(), "");
        ledger.record(voided, A);
        ledger.voidTransaction(voided.getId(), "", A);
        ledger.record(new Transfer(DAY, 500, alex.getId(), sam.getId(), ""), A);

        List<SummaryRow> rows = ledger.summaryByCategory();
        assertEquals(2, rows.size());
        SummaryRow food = rows.stream().filter(r -> r.label().equals("Food")).findFirst().orElseThrow();
        assertEquals(1000, food.expenseCents());
        assertEquals(List.of(new SummaryRow("2026-09", 4000, 1000)), ledger.summaryByMonth());
    }
}
