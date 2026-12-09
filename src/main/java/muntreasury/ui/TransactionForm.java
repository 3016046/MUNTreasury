package muntreasury.ui;

import muntreasury.logic.Ledger;
import muntreasury.logic.LedgerException;
import muntreasury.model.Category;
import muntreasury.model.Expense;
import muntreasury.model.Income;
import muntreasury.model.Member;
import muntreasury.model.Money;
import muntreasury.model.Transaction;
import muntreasury.model.TransactionType;
import muntreasury.model.Transfer;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/** The pop-up form for adding a new transaction or editing an existing one. */
public class TransactionForm extends JDialog {
    private final Ledger ledger;
    private final Transaction editing;

    private final JComboBox<TransactionType> typeBox = new JComboBox<>(TransactionType.values());
    private final JTextField dateField = new JTextField(12);
    private final JTextField amountField = new JTextField(12);
    private final JComboBox<Category> categoryBox = new JComboBox<>();
    private final JComboBox<Member> memberBox = new JComboBox<>();
    private final JComboBox<Member> toBox = new JComboBox<>();
    private final JTextField noteField = new JTextField(24);
    private final JTextField reasonField = new JTextField(24);
    private final JLabel memberLabel = new JLabel();
    private final JLabel toLabel = new JLabel("To:");
    private final JLabel errorLabel = new JLabel(" ");
    private boolean saved;

    /**
     * Shows the form and waits until it is closed.
     *
     * @param editing the transaction to edit, or null to add a new one
     * @return true if something was saved
     */
    public static boolean open(Component parent, Ledger ledger, TransactionType type, Transaction editing) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        TransactionForm form = new TransactionForm(owner, ledger, type, editing);
        form.setVisible(true);
        return form.saved;
    }

    private TransactionForm(Window owner, Ledger ledger, TransactionType type, Transaction editing) {
        super(owner, editing == null ? "New " + type.getLabel().toLowerCase()
                : "Edit transaction #" + editing.getId(), ModalityType.APPLICATION_MODAL);
        this.ledger = ledger;
        this.editing = editing;

        List<Member> members = ledger.getActiveMembers();
        memberBox.setModel(new DefaultComboBoxModel<>(members.toArray(new Member[0])));
        toBox.setModel(new DefaultComboBoxModel<>(members.toArray(new Member[0])));
        MemberRenderer renderer = new MemberRenderer();
        memberBox.setRenderer(renderer);
        toBox.setRenderer(renderer);

        dateField.putClientProperty("JTextField.placeholderText", "YYYY-MM-DD");
        amountField.putClientProperty("JTextField.placeholderText", "0.00");
        noteField.putClientProperty("JTextField.placeholderText", "e.g. Fall conference registration");
        reasonField.putClientProperty("JTextField.placeholderText", "Why is this being changed?");
        errorLabel.setForeground(Theme.expense());

        typeBox.setSelectedItem(editing == null ? type : editing.getType());
        typeBox.addActionListener(e -> updateForType());
        updateForType();

        if (editing == null) {
            dateField.setText(LocalDate.now().toString());
        } else {
            fillFrom(editing);
        }

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 18, 6, 18));
        int row = 0;
        addRow(form, row++, new JLabel("Type:"), typeBox);
        addRow(form, row++, new JLabel("Date:"), dateField);
        addRow(form, row++, new JLabel("Amount ($):"), amountField);
        addRow(form, row++, new JLabel("Category:"), categoryBox);
        addRow(form, row++, memberLabel, memberBox);
        addRow(form, row++, toLabel, toBox);
        addRow(form, row++, new JLabel("Note:"), noteField);
        if (editing != null) {
            addRow(form, row++, new JLabel("Reason:"), reasonField);
        }
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = row;
        c.gridwidth = 2;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(8, 0, 0, 0);
        errorLabel.setFont(errorLabel.getFont().deriveFont(Font.BOLD));
        form.add(errorLabel, c);

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton save = new JButton(editing == null ? "Save" : "Save changes");
        save.addActionListener(e -> save());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setBorder(BorderFactory.createEmptyBorder(6, 18, 16, 18));
        buttons.add(cancel);
        buttons.add(save);
        getRootPane().setDefaultButton(save);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(form, BorderLayout.CENTER);
        getContentPane().add(buttons, BorderLayout.SOUTH);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(amountField::requestFocusInWindow);
    }

    private static void addRow(JPanel panel, int row, JComponent label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.insets = new Insets(5, 0, 5, 10);
        c.anchor = GridBagConstraints.EAST;
        panel.add(label, c);
        c.gridx = 1;
        c.insets = new Insets(5, 0, 5, 0);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        panel.add(field, c);
    }

    private TransactionType selectedType() {
        return (TransactionType) typeBox.getSelectedItem();
    }

    /** Changes the labels and category list to fit income, expense or transfer. */
    private void updateForType() {
        TransactionType type = selectedType();
        Category previous = (Category) categoryBox.getSelectedItem();
        categoryBox.setModel(new DefaultComboBoxModel<>(Category.forType(type).toArray(new Category[0])));
        if (previous != null && previous.appliesTo(type)) {
            categoryBox.setSelectedItem(previous);
        }
        categoryBox.setEnabled(type != TransactionType.TRANSFER);
        switch (type) {
            case INCOME:
                memberLabel.setText("Received by:");
                break;
            case EXPENSE:
                memberLabel.setText("Paid by:");
                break;
            default:
                memberLabel.setText("From:");
        }
        boolean transfer = type == TransactionType.TRANSFER;
        toLabel.setVisible(transfer);
        toBox.setVisible(transfer);
        if (transfer && toBox.getSelectedItem() == memberBox.getSelectedItem() && toBox.getItemCount() > 1) {
            toBox.setSelectedIndex(memberBox.getSelectedIndex() == 0 ? 1 : 0);
        }
        if (isDisplayable()) {
            pack();
        }
    }

    private void fillFrom(Transaction t) {
        dateField.setText(t.getDate().toString());
        amountField.setText(Money.plain(t.getAmountCents()));
        categoryBox.setSelectedItem(t.getCategory());
        selectMember(memberBox, t.getMemberId());
        if (t instanceof Transfer) {
            selectMember(toBox, ((Transfer) t).getToMemberId());
        }
        noteField.setText(t.getNote());
    }

    private static void selectMember(JComboBox<Member> box, int id) {
        for (int i = 0; i < box.getItemCount(); i++) {
            if (box.getItemAt(i).getId() == id) {
                box.setSelectedIndex(i);
                return;
            }
        }
    }

    private void save() {
        LocalDate date;
        try {
            date = LocalDate.parse(dateField.getText().trim());
        } catch (DateTimeParseException e) {
            showError("Write the date as YYYY-MM-DD, e.g. " + LocalDate.now());
            return;
        }
        long cents;
        try {
            cents = Money.parse(amountField.getText());
        } catch (IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        }
        Member member = (Member) memberBox.getSelectedItem();
        if (member == null) {
            showError("Add a member first.");
            return;
        }
        Transaction t;
        switch (selectedType()) {
            case INCOME:
                t = new Income(date, cents, (Category) categoryBox.getSelectedItem(), member.getId(), noteField.getText());
                break;
            case EXPENSE:
                t = new Expense(date, cents, (Category) categoryBox.getSelectedItem(), member.getId(), noteField.getText());
                break;
            default:
                Member to = (Member) toBox.getSelectedItem();
                if (to == null) {
                    showError("Pick who receives the money.");
                    return;
                }
                t = new Transfer(date, cents, member.getId(), to.getId(), noteField.getText());
        }
        try {
            if (editing == null) {
                ledger.record(t);
            } else {
                ledger.edit(editing.getId(), t, reasonField.getText());
            }
            saved = true;
            dispose();
        } catch (LedgerException e) {
            showError(e.getMessage());
        }
    }

    private void showError(String message) {
        errorLabel.setText("<html><body style='width:300px'>" + escapeHtml(message) + "</body></html>");
        pack();
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Shows each member with how much they currently hold. */
    private class MemberRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                      boolean focus) {
            Object text = value;
            if (value instanceof Member) {
                Member m = (Member) value;
                text = m.getName() + "  (holds " + Money.format(ledger.getBalance(m.getId())) + ")";
            }
            return super.getListCellRendererComponent(list, text, index, selected, focus);
        }
    }
}
