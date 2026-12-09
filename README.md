# MUN Treasury

A website for keeping track of the Model UN club's money: who is holding it, what came in, what went out, and how much the club has in total. Everyone sees the same live numbers from any phone, tablet or computer, with nothing to install.

> Looking for the original Swing desktop app? It's kept on the [`swing-desktop` branch](../../tree/swing-desktop), and its download is on the [v1.0 release](../../releases/tag/v1.0).

## Using it

Open the club's MUN Treasury link and log in with one of two passwords. Ask the treasurer for them.

- **Viewer password:** see balances, transactions, reports and the edit history.
- **Editor password:** also add, edit and void transactions, and add or remove members. Editors type their name when logging in, so the edit history shows who changed what.

## Features

- **Members:** see who holds club money and how much each person has, updated live.
- **Transactions:** income (dues, fundraising and so on), expenses, and transfers between members. Each one has a date, amount, category, member(s) and a note.
- **Validation:** amounts must be more than $0, dates can't be in the future, and nobody can spend or hand over more than they hold.
- **Edit history:** editing or voiding never erases anything. The old version is kept and marked, and every change is logged with who made it and when.
- **Filter and sort:** by member, type, category, date range, amount range or text. Tap a member to see only their transactions.
- **Reports:** income and expenses by category or by month, with a bar chart and CSV export (it opens in Excel or Google Sheets).
- **Phones and dark mode:** the layout adapts to small screens, and ◐ switches between light and dark.

## Putting it online (one-time setup)

The website runs on **Render** and stores its data in a **Neon** PostgreSQL database. Both have free plans.

1. **Create the database.** Sign up at [neon.tech](https://neon.tech) and create a project; the default settings are fine. On the project dashboard, click **Connect** and copy the connection string. It looks like `postgresql://user:password@ep-something.neon.tech/neondb?sslmode=require`. Keep it secret.
2. **Create the website.** Sign up at [render.com](https://render.com) with your GitHub account. Click **New → Blueprint**, choose this repository, and Render reads `render.yaml`. It asks for three values:
   - `DATABASE_URL`: the Neon connection string from step 1
   - `EDITOR_PASSWORD`: the password for people who can make changes
   - `VIEWER_PASSWORD`: the password for people who can only look. It must be different from the editor password.

   Click **Apply**. The first build takes a few minutes. Your site's address (`https://mun-treasury-xxxx.onrender.com`) appears at the top of the service page.
3. Share the link and the passwords with the club.

From then on, every `git push` to `main` updates the website automatically.

**Good to know:**
- On Render's free plan the site goes to sleep after about 15 minutes without visitors. The next visit takes about a minute to wake it up, and after that it's fast.
- To change a password, edit it under the service's **Environment** tab in Render. Everyone who used the old password is logged out.
- To back up the data, use **Export CSV**, or Neon's own backup and branch features.

## Running it on your own computer

You need Java 17 or newer. You don't need to install Maven: `mvnw` downloads it.

```bash
./mvnw package
java -jar target/MUNTreasury.jar
```

Then open http://localhost:7070. Without `DATABASE_URL` set, the app runs in **local test mode**: it uses a SQLite file at `data/munt-treasury.db`, and the passwords are `editor` and `viewer`. In IntelliJ, run the **MUN Treasury** configuration.

## How the code is organised

```
src/main/java/muntreasury/
  App.java              starts the web server, reading settings from environment variables
  model/                Member, Transaction (abstract) + Income, Expense, Transfer,
                        Category and TransactionType enums, Money (cents <-> "$12.50")
  data/                 DatabaseManager: SQL over JDBC (INSERT, SELECT, SUM, GROUP BY),
                        works with PostgreSQL online and SQLite locally
  logic/                Ledger (balances, validation, filtering, reports),
                        custom exceptions (InsufficientFundsException, ValidationException),
                        MergeSort, SortOrder (Comparators), TransactionFilter, CsvExporter
  web/                  WebServer (Javalin routes and JSON API), Auth (passwords and signed logins)
src/main/resources/public/
  index.html, styles.css, app.js    the web pages (plain HTML, CSS and JavaScript)
src/test/java/muntreasury/
  logic/LedgerTest            balance and validation rules on SQLite
  logic/PostgresLedgerTest    the same tests on a real PostgreSQL server
  logic/MoneyAndSortTest, web/AuthTest
```

Techniques used:
- **Classes and inheritance:** an abstract `Transaction` with an `applyTo(balances)` method that each subclass implements differently.
- **Data structures:** an `ArrayList` for the transaction history and a `HashMap` from member id to balance.
- **Sorting:** a hand-written merge sort that takes a custom `Comparator`.
- **Money:** every amount is stored as whole cents in a `long`, so there are no floating-point rounding errors.
- **Errors:** custom checked exceptions, shown to the user as plain-language messages.
- **Security:** passwords are compared in constant time, logins are HMAC-signed cookies, wrong guesses are rate-limited, viewers can't change anything, requests from other websites are refused, and all user text is shown with `textContent` so it can't inject code.

Run the tests with `./mvnw test`. GitHub Actions also runs them on every push.
