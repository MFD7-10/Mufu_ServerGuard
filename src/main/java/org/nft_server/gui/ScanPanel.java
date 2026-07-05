package org.nft_server.gui;

import org.nft_server.cli.AppConfig;
import org.nft_server.core.ScanService;
import org.nft_server.model.Finding;
import org.nft_server.model.RiskLevel;
import org.nft_server.model.ScanReport;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 插件扫描面板:选择 JAR / 目录 → 后台扫描 → 着色表格展示发现,双击看详情。
 */
public class ScanPanel extends JPanel {

    private final AppConfig config;
    private final DefaultListModel<String> jarListModel = new DefaultListModel<>();
    private final FindingTableModel tableModel = new FindingTableModel();
    private final JTable table = new JTable(tableModel);
    private final JLabel banner = new JLabel(" 请选择插件后开始扫描 ", SwingConstants.CENTER);
    private final JProgressBar progress = new JProgressBar();
    private final JButton scanBtn = new JButton("开始扫描");
    private List<ScanReport> lastReports = new ArrayList<>();

    public ScanPanel(AppConfig config) {
        this.config = config;
        setLayout(new BorderLayout(8, 8));
        setBorder(new EmptyBorder(10, 10, 10, 10));

        add(buildTop(), BorderLayout.NORTH);
        add(buildCenter(), BorderLayout.CENTER);
        add(buildBottom(), BorderLayout.SOUTH);
    }

    /** 顶部:选择按钮 + 已选列表。 */
    private JComponent buildTop() {
        JPanel p = new JPanel(new BorderLayout(6, 6));

        JButton addJar = new JButton("选择插件 JAR...");
        JButton addDir = new JButton("选择目录...");
        JButton clear = new JButton("清空");
        addJar.addActionListener(e -> chooseJars(false));
        addDir.addActionListener(e -> chooseJars(true));
        clear.addActionListener(e -> jarListModel.clear());

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        btns.add(addJar);
        btns.add(addDir);
        btns.add(clear);

        JList<String> jarList = new JList<>(jarListModel);
        jarList.setVisibleRowCount(3);
        JScrollPane sp = new JScrollPane(jarList);
        sp.setBorder(BorderFactory.createTitledBorder("待扫描"));
        sp.setPreferredSize(new Dimension(0, 90));

        p.add(btns, BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        return p;
    }

    /** 中部:总体裁决横幅 + 结果表。 */
    private JComponent buildCenter() {
        JPanel p = new JPanel(new BorderLayout(6, 6));

        banner.setOpaque(true);
        banner.setFont(banner.getFont().deriveFont(Font.BOLD, 16f));
        banner.setBackground(new Color(0xEE, 0xEE, 0xEE));
        banner.setBorder(new EmptyBorder(8, 8, 8, 8));

        table.setRowHeight(24);
        table.getColumnModel().getColumn(0).setCellRenderer(new RiskCellRenderer(tableModel));
        table.getColumnModel().getColumn(0).setMaxWidth(70);
        table.getColumnModel().getColumn(1).setMaxWidth(140);
        table.getColumnModel().getColumn(2).setPreferredWidth(220);
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) {
                    showDetail(table.convertRowIndexToModel(table.getSelectedRow()));
                }
            }
        });

        p.add(banner, BorderLayout.NORTH);
        p.add(new JScrollPane(table), BorderLayout.CENTER);
        return p;
    }

    /** 底部:进度条 + 扫描按钮。 */
    private JComponent buildBottom() {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        progress.setStringPainted(true);
        progress.setString("就绪");
        scanBtn.addActionListener(e -> startScan());
        p.add(progress, BorderLayout.CENTER);
        p.add(scanBtn, BorderLayout.EAST);
        return p;
    }

    private void chooseJars(boolean dir) {
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(dir ? JFileChooser.DIRECTORIES_ONLY : JFileChooser.FILES_ONLY);
        fc.setMultiSelectionEnabled(!dir);
        if (!dir) {
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("JAR 插件", "jar"));
        }
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            if (dir) {
                jarListModel.addElement(fc.getSelectedFile().getAbsolutePath());
            } else {
                for (File f : fc.getSelectedFiles()) {
                    jarListModel.addElement(f.getAbsolutePath());
                }
            }
        }
    }

    private void startScan() {
        if (jarListModel.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先选择要扫描的插件或目录。",
                    "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // 收集并展开目录为具体 jar
        Set<String> targets = new LinkedHashSet<>();
        AppConfig tmp = config;
        for (int i = 0; i < jarListModel.size(); i++) {
            tmp.jars.clear();
            tmp.jars.add(jarListModel.get(i));
            try {
                targets.addAll(tmp.resolveJars());
            } catch (Exception ignored) {
            }
        }
        if (targets.isEmpty()) {
            JOptionPane.showMessageDialog(this, "未找到可扫描的 .jar 文件。",
                    "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        scanBtn.setEnabled(false);
        progress.setIndeterminate(true);
        progress.setString("扫描中...");
        List<String> jarList = new ArrayList<>(targets);
        ScanService service = new ScanService(config);

        new SwingWorker<List<ScanReport>, String>() {
            @Override
            protected List<ScanReport> doInBackground() {
                List<ScanReport> reports = new ArrayList<>();
                for (int i = 0; i < jarList.size(); i++) {
                    publish((i + 1) + "/" + jarList.size());
                    try {
                        reports.add(service.scanJar(jarList.get(i)));
                    } catch (Exception ex) {
                        // 单个失败不中断
                    }
                }
                return reports;
            }

            @Override
            protected void process(List<String> chunks) {
                progress.setString("扫描中 " + chunks.get(chunks.size() - 1));
            }

            @Override
            protected void done() {
                progress.setIndeterminate(false);
                progress.setValue(100);
                progress.setString("完成");
                scanBtn.setEnabled(true);
                try {
                    applyReports(get());
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(ScanPanel.this,
                            "扫描出错: " + ex.getMessage(), "错误", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** 汇总所有报告的发现,更新表格与总体裁决横幅。 */
    private void applyReports(List<ScanReport> reports) {
        lastReports = reports;
        List<Finding> all = new ArrayList<>();
        RiskLevel worst = RiskLevel.INFO;
        for (ScanReport r : reports) {
            all.addAll(r.getFindings());
            worst = worst.max(r.highestRisk());
        }
        tableModel.setFindings(all);

        String text = " 总体裁决:" + worst.label() + " —— " + verdictText(worst)
                + "   (扫描 " + reports.size() + " 个插件,发现 " + all.size() + " 条)";
        banner.setText(text);
        banner.setBackground(bannerColor(worst));
        banner.setForeground(worst == RiskLevel.MEDIUM || worst == RiskLevel.INFO
                ? Color.BLACK : Color.WHITE);
    }

    private String verdictText(RiskLevel r) {
        return switch (r) {
            case CRITICAL -> "极可能含后门,强烈建议不要使用";
            case HIGH -> "存在高危行为,需人工审计";
            case MEDIUM -> "存在敏感操作,建议复核";
            case LOW -> "轻微关注点";
            case INFO -> "未见明显风险";
        };
    }

    private Color bannerColor(RiskLevel r) {
        return switch (r) {
            case CRITICAL -> new Color(0x8E, 0x00, 0x00);
            case HIGH -> new Color(0xD9, 0x53, 0x4F);
            case MEDIUM -> new Color(0xF0, 0xAD, 0x4E);
            case LOW -> new Color(0x5B, 0xC0, 0xDE);
            case INFO -> new Color(0xDD, 0xF0, 0xDD);
        };
    }

    /** 双击某行:展示完整证据及关联的 AI 研判。 */
    private void showDetail(int modelRow) {
        Finding f = tableModel.getFinding(modelRow);
        StringBuilder sb = new StringBuilder();
        sb.append("风险等级:").append(f.getRisk().label()).append('\n');
        sb.append("类别:").append(f.categoryLabel()).append('\n');
        sb.append("位置:").append(f.location()).append('\n');
        sb.append("证据:\n").append(f.getEvidence()).append("\n\n");

        // 找关联的 AI 研判(按 类#方法 前缀匹配)
        String key = f.getClassName() + "#" + f.getMethodName();
        for (ScanReport r : lastReports) {
            for (ScanReport.AiEvaluation e : r.getAiEvaluations()) {
                if (e.target != null && (e.target.equals(key) || e.target.startsWith(key)
                        || key.startsWith(e.target))) {
                    sb.append("── AI 研判 ──\n");
                    sb.append("结论:").append(e.verdict).append('\n');
                    sb.append("解释:").append(e.explanation).append('\n');
                    break;
                }
            }
        }

        JTextArea area = new JTextArea(sb.toString(), 14, 50);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        JOptionPane.showMessageDialog(this, new JScrollPane(area),
                "发现详情", JOptionPane.PLAIN_MESSAGE);
    }
}
