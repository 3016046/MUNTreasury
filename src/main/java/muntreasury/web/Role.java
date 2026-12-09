package muntreasury.web;

/** What a logged-in person is allowed to do. */
public enum Role {
    /** Can see balances, transactions, reports and history. */
    VIEWER,
    /** Can also add, edit and void transactions and manage members. */
    EDITOR
}
