package muntreasury.ui;

import muntreasury.model.Money;
import muntreasury.model.SummaryRow;

import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;

/** A simple hand-drawn horizontal bar chart of income and expenses per row. */
public class BarChartPanel extends JPanel {
    private static final int ROW_HEIGHT = 46;
    private static final int TOP = 34;
    private static final int PAD = 16;
    private List<SummaryRow> rows = new ArrayList<>();

    public BarChartPanel() {
        setOpaque(true);
    }

    public void setRows(List<SummaryRow> rows) {
        this.rows = new ArrayList<>(rows);
        revalidate();
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(360, TOP + Math.max(1, rows.size()) * ROW_HEIGHT + PAD);
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(UIManager.getFont("Label.font"));
        FontMetrics fm = g2.getFontMetrics();

        // Legend
        drawLegend(g2, fm, PAD, 18, Theme.income(), "Income");
        drawLegend(g2, fm, PAD + 90, 18, Theme.expense(), "Expenses");

        if (rows.isEmpty()) {
            g2.setColor(Theme.muted());
            g2.drawString("No income or expenses recorded yet.", PAD, TOP + 24);
            g2.dispose();
            return;
        }

        long max = 1;
        int labelWidth = 0;
        for (SummaryRow r : rows) {
            max = Math.max(max, Math.max(r.incomeCents(), r.expenseCents()));
            labelWidth = Math.max(labelWidth, fm.stringWidth(r.label()));
        }
        labelWidth = Math.min(labelWidth, 150);
        int valueWidth = fm.stringWidth(Money.format(max)) + 8;
        int barX = PAD + labelWidth + 12;
        int barMax = Math.max(40, getWidth() - barX - valueWidth - PAD);

        int y = TOP;
        for (SummaryRow r : rows) {
            g2.setColor(getForeground());
            g2.drawString(clip(r.label(), fm, labelWidth), PAD, y + ROW_HEIGHT / 2 + fm.getAscent() / 2 - 2);
            drawBar(g2, fm, barX, y + 6, barMax, r.incomeCents(), max, Theme.income());
            drawBar(g2, fm, barX, y + 23, barMax, r.expenseCents(), max, Theme.expense());
            y += ROW_HEIGHT;
        }
        g2.dispose();
    }

    private void drawBar(Graphics2D g2, FontMetrics fm, int x, int y, int barMax, long value, long max, java.awt.Color color) {
        int height = 14;
        if (value <= 0) {
            return;
        }
        int width = (int) Math.round((double) value / max * barMax);
        g2.setColor(color);
        g2.fillRoundRect(x, y, Math.max(width, 3), height, 6, 6);
        g2.setColor(Theme.muted());
        g2.drawString(Money.format(value), x + Math.max(width, 3) + 6, y + height - 3);
    }

    private void drawLegend(Graphics2D g2, FontMetrics fm, int x, int y, java.awt.Color color, String text) {
        g2.setColor(color);
        g2.fillRoundRect(x, y - 10, 12, 12, 4, 4);
        g2.setColor(getForeground());
        g2.drawString(text, x + 18, y);
    }

    private static String clip(String text, FontMetrics fm, int width) {
        if (fm.stringWidth(text) <= width) {
            return text;
        }
        String s = text;
        while (s.length() > 1 && fm.stringWidth(s + "…") > width) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }
}
