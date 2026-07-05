package org.nft_server.gui;

import org.nft_server.model.RiskLevel;

import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.Color;
import java.awt.Component;

/**
 * 风险列着色渲染器。按等级给背景上色,颜色由 Swing 绘制,无终端乱码问题。
 */
public class RiskCellRenderer extends DefaultTableCellRenderer {

    private final FindingTableModel model;

    public RiskCellRenderer(FindingTableModel model) {
        this.model = model;
        setHorizontalAlignment(SwingConstants.CENTER);
    }

    private static Color bgOf(RiskLevel r) {
        return switch (r) {
            case CRITICAL -> new Color(0x8E, 0x00, 0x00);
            case HIGH -> new Color(0xD9, 0x53, 0x4F);
            case MEDIUM -> new Color(0xF0, 0xAD, 0x4E);
            case LOW -> new Color(0x5B, 0xC0, 0xDE);
            case INFO -> new Color(0x90, 0x90, 0x90);
        };
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value,
                                                   boolean isSelected, boolean hasFocus,
                                                   int row, int column) {
        Component c = super.getTableCellRendererComponent(
                table, value, isSelected, hasFocus, row, column);
        int modelRow = table.convertRowIndexToModel(row);
        RiskLevel r = model.riskAt(modelRow);
        Color bg = bgOf(r);
        c.setBackground(bg);
        // 中危用深字色以保证可读,其余用白字
        c.setForeground(r == RiskLevel.MEDIUM ? Color.BLACK : Color.WHITE);
        return c;
    }
}
