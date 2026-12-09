package muntreasury.ui;

import muntreasury.logic.CsvExporter;
import muntreasury.logic.Ledger;
import muntreasury.logic.LedgerException;
import muntreasury.logic.SortOrder;
import muntreasury.logic.TransactionFilter;
import muntreasury.model.Category;
import muntreasury.model.HistoryEntry;
import muntreasury.model.Member;
import muntreasury.model.Money;
import muntreasury.model.Transaction;
import muntreasury.model.TransactionType;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** The main window: members on the left, transactions/reports/history tabs on the right. */
public class MainWindow extends JFrame {
    private static final String ALL_MEMBERS = "All members";
    private static final String ALL_TYPES = "All types";
    private static final String ALL_CATEGORIES = "All categories";

    private final Ledger ledger;

    private final JLabel totalLabel = new JLabel();
    private final MemberModel memberModel = new MemberModel();
    private final JTable memberTable = new JTable(memberModel);

    private final TransactionModel txModel = new TransactionModel();
    private final JTable txTable = new JTable(txModel);
    private final JComboBox<Object> memberFilter = new JComboBox<>();
    private final JComboBox<Object> typeFilter = new JComboBox<>();
    private final JComboBox<Object> categoryFilter = new JComboBox<>();
    private final JComboBox<SortOrder> sortBox = new JComboBox<>(SortOrder.values());
    private final JTextField fromField = smallField("From date", 8);
    private final JTextField toField = smallField("To date", 8);
    private final JTextField minField = smallField("Min $", 5);
    private final JTextField maxField = smallField("Max $", 5);
    private final JTextField searchField = smallField("Search notes, names…", 12);
    private final JCheckBox showVoided = new JCheckBox("Show voided");
    private final JLabel countLabel = new JLabel();

    private final ReportView reportView;
    private final HistoryModel historyModel = new HistoryModel();

    public MainWindow(Ledger ledger) {
        super("MUN Treasury");
        this.ledger = ledger;
        this.reportView = new ReportView(ledger);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(980, 600));
        setSize(1200, 740);
        setLocationRelativeTo(null);

        setJMenuBar(buildMenuBar());
        JPanel root = new JPanel(new BorderLayout());
        root.add(buildHeader(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Transactions", buildTransactionsTab());
        tabs.addTab("Reports", reportView);
        tabs.addTab("Edit history", buildHistoryTab());

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, buildMembersPanel(), tabs);
        split.setDividerLocation(280);
        split.setBorder(BorderFactory.createEmptyBorder());
        root.add(split, BorderLayout.CENTER);
        setContentPane(root);

        ledger.addChangeListener(this::refreshAll);
        refreshAll();
    }

    // ---------- Layout ----------

    private JMenuBar buildMenuBar() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        JMenuItem export = new JMenuItem("Export transactions to CSV…");
        export.addActionListener(e -> exportTransactions());
        JMenuItem folder = new JMenuItem("Show data folder");
        folder.addActionListener(e -> showDataFolder());
        file.add(export);
        file.add(folder);
        JMenu view = new JMenu("View");
        JCheckBoxMenuItem dark = new JCheckBoxMenuItem("Dark mode", Theme.isDark());
        dark.addActionListener(e -> {
            Theme.switchTo(dark.isSelected());
            refreshAll();
        });
        view.add(dark);
        bar.add(file);
        bar.add(view);
        return bar;
    }

    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, javax.swing.UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(14, 20, 14, 20)));

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("MUN Treasury");
        title.setFont(Theme.scaled(title.getFont(), 10, Font.BOLD));
        JLabel subtitle = new JLabel("Model UN club funds: who holds what, and where it went");
        subtitle.setForeground(Theme.muted());
        titles.add(title);
        titles.add(subtitle);

        JPanel total = new JPanel();
        total.setOpaque(false);
        total.setLayout(new BoxLayout(total, BoxLayout.Y_AXIS));
        JLabel caption = new JLabel("Club total");
        caption.setForeground(Theme.muted());
        caption.setAlignmentX(Component.RIGHT_ALIGNMENT);
        totalLabel.setFont(Theme.scaled(totalLabel.getFont(), 14, Font.BOLD));
        totalLabel.setAlignmentX(Component.RIGHT_ALIGNMENT);
        total.add(caption);
        total.add(totalLabel);

        header.add(titles, BorderLayout.WEST);
        header.add(total, BorderLayout.EAST);
        return header;
    }

    private JComponent buildMembersPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 6));
        JLabel heading = new JLabel("Who holds the money");
        heading.setFont(Theme.scaled(heading.getFont(), 2, Font.BOLD));

        memberTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        memberTable.getTableHeader().setReorderingAllowed(false);
        memberTable.setFillsViewportHeight(true);
        memberTable.getColumnModel().getColumn(1).setCellRenderer(new MoneyRenderer());
        memberTable.setToolTipText("Double-click a member to see only their transactions");
        memberTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = memberTable.getSelectedRow();
                if (e.getClickCount() == 2 && row >= 0) {
                    memberFilter.setSelectedItem(memberModel.members.get(row));
                }
            }
        });

        JButton add = new JButton("Add member");
        add.addActionListener(e -> addMember());
        JButton remove = new JButton("Remove");
        remove.addActionListener(e -> removeMember());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttons.add(add);
        buttons.add(Box.createHorizontalStrut(8));
        buttons.add(remove);

        panel.add(heading, BorderLayout.NORTH);
        panel.add(new JScrollPane(memberTable), BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.SOUTH);
        panel.setMinimumSize(new Dimension(220, 200));
        return panel;
    }

    private JComponent buildTransactionsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 12));

        typeFilter.addItem(ALL_TYPES);
        for (TransactionType t : TransactionType.values()) {
            typeFilter.addItem(t);
        }
        categoryFilter.addItem(ALL_CATEGORIES);
        for (Category c : Category.values()) {
            categoryFilter.addItem(c);
        }
        memberFilter.addItem(ALL_MEMBERS);

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row1.add(memberFilter);
        row1.add(typeFilter);
        row1.add(categoryFilter);
        row1.add(Box.createHorizontalStrut(10));
        row1.add(new JLabel("Sort:"));
        row1.add(sortBox);
        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row2.add(fromField);
        row2.add(toField);
        row2.add(minField);
        row2.add(maxField);
        row2.add(searchField);
        row2.add(showVoided);
        JButton clear = new JButton("Clear filters");
        clear.addActionListener(e -> clearFilters());
        row2.add(clear);
        JPanel filters = new JPanel();
        filters.setLayout(new BoxLayout(filters, BoxLayout.Y_AXIS));
        row1.setAlignmentX(Component.LEFT_ALIGNMENT);
        row2.setAlignmentX(Component.LEFT_ALIGNMENT);
        filters.add(row1);
        filters.add(Box.createVerticalStrut(6));
        filters.add(row2);

        for (JComboBox<?> box : List.of(memberFilter, typeFilter, categoryFilter, sortBox)) {
            box.addActionListener(e -> refreshTransactions());
        }
        showVoided.addActionListener(e -> refreshTransactions());
        DocumentListener onType = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) {
                refreshTransactions();
            }

            public void removeUpdate(DocumentEvent e) {
                refreshTransactions();
            }

            public void changedUpdate(DocumentEvent e) {
                refreshTransactions();
            }
        };
        for (JTextField f : List.of(fromField, toField, minField, maxField, searchField)) {
            f.getDocument().addDocumentListener(onType);
        }
        fromField.setToolTipText("Show transactions on or after this date (YYYY-MM-DD)");
        toField.setToolTipText("Show transactions on or before this date (YYYY-MM-DD)");

        txTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        txTable.setFillsViewportHeight(true);
        txTable.getTableHeader().setReorderingAllowed(false);
        txTable.setDefaultRenderer(Object.class, new TransactionRenderer());
        int[] widths = {45, 95, 75, 120, 170, 100, 260, 140};
        for (int i = 0; i < widths.length; i++) {
            txTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        txTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && txTable.getSelectedRow() >= 0) {
                    editSelected();
                }
            }
        });

        JButton income = new JButton("+ Income");
        income.addActionListener(e -> newTransaction(TransactionType.INCOME));
        JButton expense = new JButton("− Expense");
        expense.addActionListener(e -> newTransaction(TransactionType.EXPENSE));
        JButton transfer = new JButton("⇄ Transfer");
        transfer.addActionListener(e -> newTransaction(TransactionType.TRANSFER));
        JButton edit = new JButton("Edit…");
        edit.addActionListener(e -> editSelected());
        JButton voidButton = new JButton("Void…");
        voidButton.addActionListener(e -> voidSelected());
        JButton export = new JButton("Export CSV…");
        export.addActionListener(e -> exportTransactions());
        income.putClientProperty("JButton.buttonType", "default");

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.add(income);
        left.add(expense);
        left.add(transfer);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        countLabel.setForeground(Theme.muted());
        right.add(countLabel);
        right.add(edit);
        right.add(voidButton);
        right.add(export);
        JPanel actions = new JPanel(new BorderLayout());
        actions.add(left, BorderLayout.WEST);
        actions.add(right, BorderLayout.EAST);

        panel.add(filters, BorderLayout.NORTH);
        panel.add(new JScrollPane(txTable), BorderLayout.CENTER);
        panel.add(actions, BorderLayout.SOUTH);
        return panel;
    }

    private JComponent buildHistoryTab() {
        JTable table = new JTable(historyModel);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        int[] widths = {150, 120, 50, 700};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        JLabel note = new JLabel("Every change is recorded here. Edited and voided transactions are kept, "
                + "never erased. Tick \"Show voided\" on the Transactions tab to see them.");
        note.setForeground(Theme.muted());
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 12));
        panel.add(note, BorderLayout.NORTH);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        return panel;
    }

    private static JTextField smallField(String placeholder, int columns) {
        JTextField field = new JTextField(columns);
        field.putClientProperty("JTextField.placeholderText", placeholder);
        field.putClientProperty("JTextField.showClearButton", true);
        return field;
    }

    // ---------- Refreshing ----------

    private void refreshAll() {
        totalLabel.setText(Money.format(ledger.getClubTotal()));
        memberModel.setMembers(ledger.getActiveMembers());
        refreshMemberFilter();
        refreshTransactions();
        reportView.refresh();
        historyModel.setEntries(ledger.getHistory());
    }

    /** Rebuilds the member dropdown, keeping the current choice if that member still exists. */
    private void refreshMemberFilter() {
        Object selected = memberFilter.getSelectedItem();
        Integer selectedId = selected instanceof Member ? ((Member) selected).getId() : null;
        DefaultComboBoxModel<Object> model = new DefaultComboBoxModel<>();
        model.addElement(ALL_MEMBERS);
        Object toSelect = ALL_MEMBERS;
        for (Member m : ledger.getActiveMembers()) {
            model.addElement(m);
            if (selectedId != null && m.getId() == selectedId) {
                toSelect = m;
            }
        }
        model.setSelectedItem(toSelect);
        memberFilter.setModel(model);
    }

    private void refreshTransactions() {
        TransactionFilter filter = new TransactionFilter()
                .includeVoided(showVoided.isSelected())
                .text(searchField.getText())
                .from(parseDate(fromField))
                .to(parseDate(toField))
                .minCents(parseMoney(minField))
                .maxCents(parseMoney(maxField));
        Object member = memberFilter.getSelectedItem();
        if (member instanceof Member) {
            filter.member(((Member) member).getId());
        }
        Object type = typeFilter.getSelectedItem();
        if (type instanceof TransactionType) {
            filter.type((TransactionType) type);
        }
        Object category = categoryFilter.getSelectedItem();
        if (category instanceof Category) {
            filter.category((Category) category);
        }
        SortOrder order = (SortOrder) sortBox.getSelectedItem();
        List<Transaction> rows = ledger.filter(filter, order == null ? SortOrder.NEWEST : order);
        txModel.setRows(rows);
        long net = 0;
        for (Transaction t : rows) {
            if (!t.isVoided()) {
                net += t.clubEffect();
            }
        }
        countLabel.setText(rows.size() + (rows.size() == 1 ? " transaction" : " transactions")
                + "  ·  net " + Money.format(net) + "   ");
    }

    /** Reads a date filter box. Shows a red outline and ignores it if it is not a valid date. */
    private static LocalDate parseDate(JTextField field) {
        String text = field.getText().trim();
        field.putClientProperty("JComponent.outline", null);
        if (text.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            field.putClientProperty("JComponent.outline", "error");
            return null;
        }
    }

    private static Long parseMoney(JTextField field) {
        String text = field.getText().trim();
        field.putClientProperty("JComponent.outline", null);
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Money.parse(text);
        } catch (IllegalArgumentException e) {
            field.putClientProperty("JComponent.outline", "error");
            return null;
        }
    }

    private void clearFilters() {
        for (JTextField f : List.of(fromField, toField, minField, maxField, searchField)) {
            f.setText("");
        }
        memberFilter.setSelectedIndex(0);
        typeFilter.setSelectedIndex(0);
        categoryFilter.setSelectedIndex(0);
        sortBox.setSelectedIndex(0);
        showVoided.setSelected(false);
        refreshTransactions();
    }

    // ---------- Actions ----------

    private void addMember() {
        String name = JOptionPane.showInputDialog(this, "Member's name:", "Add member", JOptionPane.PLAIN_MESSAGE);
        if (name == null) {
            return;
        }
        try {
            ledger.addMember(name);
        } catch (LedgerException e) {
            showError(e.getMessage());
        }
    }

    private void removeMember() {
        int row = memberTable.getSelectedRow();
        if (row < 0) {
            showError("Select a member in the list first.");
            return;
        }
        Member m = memberModel.members.get(row);
        int answer = JOptionPane.showConfirmDialog(this,
                "Remove " + m.getName() + "? Their past transactions will be kept.",
                "Remove member", JOptionPane.OK_CANCEL_OPTION);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            ledger.removeMember(m.getId());
        } catch (LedgerException e) {
            showError(e.getMessage());
        }
    }

    private void newTransaction(TransactionType type) {
        int needed = type == TransactionType.TRANSFER ? 2 : 1;
        if (ledger.getActiveMembers().size() < needed) {
            showError(type == TransactionType.TRANSFER
                    ? "You need at least two members to make a transfer."
                    : "Add a member first, using \"Add member\" on the left.");
            return;
        }
        TransactionForm.open(this, ledger, type, null);
    }

    private Transaction selectedTransaction() {
        int row = txTable.getSelectedRow();
        if (row < 0) {
            showError("Select a transaction in the table first.");
            return null;
        }
        return txModel.rows.get(row);
    }

    private void editSelected() {
        Transaction t = selectedTransaction();
        if (t == null) {
            return;
        }
        if (t.isVoided()) {
            showError("This transaction was voided or already edited, so it can't be changed.");
            return;
        }
        TransactionForm.open(this, ledger, t.getType(), t);
    }

    private void voidSelected() {
        Transaction t = selectedTransaction();
        if (t == null) {
            return;
        }
        if (t.isVoided()) {
            showError("This transaction is already voided.");
            return;
        }
        String reason = JOptionPane.showInputDialog(this,
                "Void this transaction?\n" + ledger.describe(t)
                        + "\n\nIt will stay in the records, marked as voided.\nReason (optional):",
                "Void transaction", JOptionPane.WARNING_MESSAGE);
        if (reason == null) {
            return;
        }
        try {
            ledger.voidTransaction(t.getId(), reason);
        } catch (LedgerException e) {
            showError(e.getMessage());
        }
    }

    private void exportTransactions() {
        Path file = FileDialogs.chooseCsv(this, "transactions-" + LocalDate.now() + ".csv");
        if (file == null) {
            return;
        }
        try {
            CsvExporter.writeTransactions(file, txModel.rows, ledger);
            JOptionPane.showMessageDialog(this, "Saved " + txModel.rows.size() + " transactions to "
                    + file.getFileName() + ".", "Export", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException e) {
            showError("Could not save the file: " + e.getMessage());
        }
    }

    private void showDataFolder() {
        Path folder = ledger.getDataFile().toAbsolutePath().getParent();
        try {
            Desktop.getDesktop().open(folder.toFile());
        } catch (IOException | UnsupportedOperationException e) {
            JOptionPane.showMessageDialog(this, "The data is saved in:\n" + folder);
        }
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(this, message, "MUN Treasury", JOptionPane.WARNING_MESSAGE);
    }

    // ---------- Table models and renderers ----------

    private class MemberModel extends AbstractTableModel {
        private List<Member> members = new ArrayList<>();

        void setMembers(List<Member> members) {
            this.members = members;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return members.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int col) {
            return col == 0 ? "Member" : "Holds";
        }

        @Override
        public Object getValueAt(int row, int col) {
            Member m = members.get(row);
            return col == 0 ? m.getName() : (Object) ledger.getBalance(m.getId());
        }
    }

    private class TransactionModel extends AbstractTableModel {
        private final String[] columns = {"#", "Date", "Type", "Category", "Member(s)", "Amount", "Note", "Status"};
        private List<Transaction> rows = new ArrayList<>();

        void setRows(List<Transaction> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int col) {
            return columns[col];
        }

        @Override
        public Object getValueAt(int row, int col) {
            Transaction t = rows.get(row);
            switch (col) {
                case 0:
                    return t.getId();
                case 1:
                    return t.getDate().toString();
                case 2:
                    return t.getType().getLabel();
                case 3:
                    return t.getCategory().getLabel();
                case 4:
                    return ledger.describeMembers(t);
                case 5:
                    switch (t.getType()) {
                        case INCOME:
                            return "+" + Money.format(t.getAmountCents());
                        case EXPENSE:
                            return "−" + Money.format(t.getAmountCents());
                        default:
                            return Money.format(t.getAmountCents());
                    }
                case 6:
                    return t.getNote();
                default:
                    return ledger.statusOf(t);
            }
        }
    }

    /** Colours amounts green/red and greys out voided rows. */
    private class TransactionRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus,
                                                       int row, int col) {
            super.getTableCellRendererComponent(table, value, selected, focus, row, col);
            Transaction t = txModel.rows.get(row);
            setHorizontalAlignment(col == 5 ? SwingConstants.RIGHT : col == 0 ? SwingConstants.CENTER : SwingConstants.LEFT);
            setToolTipText(col == 6 && !t.getNote().isEmpty() ? t.getNote() : null);
            if (!selected) {
                if (t.isVoided()) {
                    setForeground(Theme.muted());
                } else if (col == 5 && t.getType() == TransactionType.INCOME) {
                    setForeground(Theme.income());
                } else if (col == 5 && t.getType() == TransactionType.EXPENSE) {
                    setForeground(Theme.expense());
                } else {
                    setForeground(table.getForeground());
                }
            }
            return this;
        }
    }

    private static class MoneyRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus,
                                                       int row, int col) {
            super.getTableCellRendererComponent(table, Money.format((Long) value), selected, focus, row, col);
            setHorizontalAlignment(SwingConstants.RIGHT);
            return this;
        }
    }

    private static class HistoryModel extends AbstractTableModel {
        private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        private List<HistoryEntry> entries = new ArrayList<>();

        void setEntries(List<HistoryEntry> entries) {
            this.entries = entries;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int col) {
            return new String[]{"When", "Action", "#", "Details"}[col];
        }

        @Override
        public Object getValueAt(int row, int col) {
            HistoryEntry e = entries.get(row);
            switch (col) {
                case 0:
                    return e.time().format(TIME);
                case 1:
                    return e.action();
                case 2:
                    return e.transactionId() == null ? "" : e.transactionId();
                default:
                    return e.details();
            }
        }
    }
}
