package muntreasury.ui;

import muntreasury.logic.CsvExporter;
import muntreasury.logic.Ledger;
import muntreasury.model.Money;
import muntreasury.model.SummaryRow;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The Reports tab: totals by category or month, a bar chart, and CSV export. */
public class ReportView extends JPanel {
    private static final String BY_CATEGORY = "By category";
    private static final String BY_MONTH = "By month";

    private final Ledger ledger;
    private final JComboBox<String> groupBox = new JComboBox<>(new String[]{BY_CATEGORY, BY_MONTH});
    private final SummaryModel model = new SummaryModel();
    private final BarChartPanel chart = new BarChartPanel();
    private final JLabel totals = new JLabel();

    public ReportView(Ledger ledger) {
        super(new BorderLayout(0, 10));
        this.ledger = ledger;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JButton export = new JButton("Export CSV…");
        export.addActionListener(e -> exportCsv());
        groupBox.addActionListener(e -> refresh());

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.X_AXIS));
        top.add(new JLabel("Group: "));
        top.add(groupBox);
        top.add(Box.createHorizontalGlue());
        top.add(export);
        groupBox.setMaximumSize(groupBox.getPreferredSize());

        JTable table = new JTable(model);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        DefaultTableCellRenderer money = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                                                           int row, int col) {
                long cents = (Long) value;
                super.getTableCellRendererComponent(t, Money.format(cents), selected, focus, row, col);
                setHorizontalAlignment(SwingConstants.RIGHT);
                if (!selected) {
                    setForeground(col == 1 ? Theme.income() : col == 2 ? Theme.expense()
                            : cents < 0 ? Theme.expense() : t.getForeground());
                }
                return this;
            }
        };
        for (int i = 1; i <= 3; i++) {
            table.getColumnModel().getColumn(i).setCellRenderer(money);
        }

        JScrollPane chartScroll = new JScrollPane(chart);
        chartScroll.setBorder(BorderFactory.createEmptyBorder());
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), chartScroll);
        split.setResizeWeight(0.5);
        split.setBorder(BorderFactory.createEmptyBorder());

        add(top, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        add(totals, BorderLayout.SOUTH);
        refresh();
    }

    public void refresh() {
        boolean byMonth = BY_MONTH.equals(groupBox.getSelectedItem());
        List<SummaryRow> rows = byMonth ? ledger.summaryByMonth() : ledger.summaryByCategory();
        model.setRows(rows, byMonth ? "Month" : "Category");
        chart.setRows(rows);
        long income = 0;
        long expense = 0;
        for (SummaryRow r : rows) {
            income += r.incomeCents();
            expense += r.expenseCents();
        }
        totals.setText("Total income " + Money.format(income) + "    ·    Total expenses " + Money.format(expense)
                + "    ·    Net " + Money.format(income - expense));
    }

    private void exportCsv() {
        boolean byMonth = BY_MONTH.equals(groupBox.getSelectedItem());
        Path file = FileDialogs.chooseCsv(this, byMonth ? "summary-by-month.csv" : "summary-by-category.csv");
        if (file == null) {
            return;
        }
        try {
            CsvExporter.writeSummary(file, byMonth ? "Month" : "Category", model.rows);
            JOptionPane.showMessageDialog(this, "Saved " + file.getFileName() + ".", "Export",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not save the file: " + ex.getMessage(), "Export",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private static class SummaryModel extends AbstractTableModel {
        private List<SummaryRow> rows = new ArrayList<>();
        private String labelHeader = "Category";

        void setRows(List<SummaryRow> rows, String labelHeader) {
            this.rows = rows;
            boolean headerChanged = !labelHeader.equals(this.labelHeader);
            this.labelHeader = labelHeader;
            if (headerChanged) {
                fireTableStructureChanged();
            } else {
                fireTableDataChanged();
            }
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int col) {
            return new String[]{labelHeader, "Income", "Expenses", "Net"}[col];
        }

        @Override
        public Object getValueAt(int row, int col) {
            SummaryRow r = rows.get(row);
            switch (col) {
                case 0:
                    return r.label();
                case 1:
                    return r.incomeCents();
                case 2:
                    return r.expenseCents();
                default:
                    return r.netCents();
            }
        }
    }
}
