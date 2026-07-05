package org.nft_server.gui;

import org.nft_server.model.Finding;
import org.nft_server.model.RiskLevel;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * findings 的表格模型。列:风险 / 类别 / 位置 / 证据。按风险从高到低排序。
 */
public class FindingTableModel extends AbstractTableModel {

    private static final String[] COLS = {"风险", "类别", "位置", "证据"};
    private final List<Finding> rows = new ArrayList<>();

    public void setFindings(List<Finding> findings) {
        rows.clear();
        rows.addAll(findings);
        rows.sort(Comparator.comparingInt((Finding f) -> f.getRisk().weight()).reversed());
        fireTableDataChanged();
    }

    public Finding getFinding(int row) {
        return rows.get(row);
    }

    public RiskLevel riskAt(int row) {
        return rows.get(row).getRisk();
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLS.length;
    }

    @Override
    public String getColumnName(int col) {
        return COLS[col];
    }

    @Override
    public Object getValueAt(int row, int col) {
        Finding f = rows.get(row);
        return switch (col) {
            case 0 -> f.getRisk().label();
            case 1 -> f.categoryLabel();
            case 2 -> f.location();
            case 3 -> f.getEvidence();
            default -> "";
        };
    }
}
