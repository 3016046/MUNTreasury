# MUN Treasury

A desktop app for keeping track of the Model UN club's money: who is holding it, what came in, what went out, and how much the club has in total.

## Running it

You need **Java 17 or newer**. To check, open a terminal and type `java -version`. If you don't have it, install the free **Temurin 17 (LTS)** from [adoptium.net](https://adoptium.net/).

### Option A: download the app (easiest)

1. Go to this repository's **Releases** page on GitHub and download `MUNTreasury.jar`.
2. Double-click it. If your computer won't open it that way, open a terminal in the download folder and run:
   ```bash
   java -jar MUNTreasury.jar
   ```
   On a Mac, if you see "unidentified developer", right-click the file, choose **Open**, then click **Open** again.

### Option B: build it from the source code

```bash
git clone <this repository's URL>
cd MUNTreasury
./mvnw package          # on Windows: mvnw.cmd package
java -jar target/MUNTreasury.jar
```

You don't need to install Maven: `mvnw` downloads it automatically the first time.

### Where the data is kept

Everything is saved automatically in `MUNTreasury/treasury.db`, inside your home folder. **File → Show data folder** opens it. To back up the books, copy that file. Each computer keeps its own data file.

To try the app without touching your real data, give it a different file: `java -jar MUNTreasury.jar test.db`

## Features

- **Members:** add the people who hold club money and see each person's balance live. A member can only be removed once they hold $0, and their past transactions are kept.
- **Transactions:** income (dues, fundraising and so on), expenses, and transfers between members. Each one has a date, amount, category, member(s) and a note.
- **Validation:** amounts must be more than $0, dates can't be in the future, and nobody can spend or hand over more than they hold.
- **Edit history:** editing or voiding a transaction never erases it. The old version is kept and marked, and the **Edit history** tab logs every change.
- **Filter and sort:** by member, type, category, date range, amount range or text. Double-click a member to see only their transactions.
- **Reports:** income and expenses grouped by category or by month, with a bar chart and CSV export.
- **Light and dark mode:** View → Dark mode.

## How the code is organised

```
src/main/java/muntreasury/
  App.java              starts the app
  model/                Member, Transaction (abstract) + Income, Expense, Transfer,
                        Category and TransactionType enums, Money (cents <-> "$12.50")
  data/                 DatabaseManager: SQLite via JDBC (INSERT, SELECT, SUM, GROUP BY)
  logic/                Ledger (balances, validation, filtering, reports),
                        custom exceptions (InsufficientFundsException, ValidationException),
                        MergeSort, SortOrder (Comparators), TransactionFilter, CsvExporter
  ui/                   MainWindow, TransactionForm, ReportView, BarChartPanel, Theme
src/test/java/muntreasury/logic/
  LedgerTest, MoneyAndSortTest (JUnit 5)
```

Techniques used:
- **Classes and inheritance:** an abstract `Transaction` with an `applyTo(balances)` method that each subclass implements differently.
- **Data structures:** an `ArrayList` for the transaction history and a `HashMap` from member id to balance.
- **Sorting:** a hand-written merge sort that takes a custom `Comparator`.
- **Money:** every amount is stored as whole cents in a `long`, so there are no floating-point rounding errors.
- **Errors:** custom checked exceptions, shown to the user as plain-language messages.

Run the tests with `./mvnw test`.

## Publishing a new version

GitHub Actions (`.github/workflows/build.yml`) runs the tests on every push. To publish a downloadable version, push a tag:

```bash
git tag v1.0
git push origin v1.0
```

A few minutes later, a Release with `MUNTreasury.jar` attached appears on the Releases page.
