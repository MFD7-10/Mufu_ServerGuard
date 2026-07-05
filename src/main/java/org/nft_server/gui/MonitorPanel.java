package org.nft_server.gui;

import org.nft_server.cli.AppConfig;
import org.nft_server.core.ScanService;
import org.nft_server.model.ScanReport;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.file.Path;

/**
 * 运行时监控面板:展示挂载命令(可复制)+ 分析 Agent 采集的网络日志。
 */
public class MonitorPanel extends JPanel {

    private final AppConfig config;
    private final FindingTableModel tableModel = new FindingTableModel();
    private final JTable table = new JTable(tableModel);
    private final JTextField logField = new JTextField();

    public MonitorPanel(AppConfig config) {
        this.config = config;
        setLayout(new BorderLayout(8, 8));
        setBorder(new EmptyBorder(10, 10, 10, 10));
        add(buildTop(), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        table.setRowHeight(24);
        table.getColumnModel().getColumn(0).setCellRenderer(new RiskCellRenderer(tableModel));
        table.getColumnModel().getColumn(0).setMaxWidth(70);
        table.getColumnModel().getColumn(1).setMaxWidth(140);
    }

    private JComponent buildTop() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));

        JTextArea help = new JTextArea(
                "排查已上线插件的可疑外连:把本工具作为 -javaagent 挂到服务器(需重启一次),"
                + "运行一段时间后在下方选择采集到的日志进行分析。\n"
                + "注意:只能捕获 Java 层外连;native 加固后门若走原生 socket 抓不到。");
        help.setEditable(false);
        help.setLineWrap(true);
        help.setWrapStyleWord(true);
        help.setOpaque(false);
        help.setBorder(new EmptyBorder(0, 0, 6, 0));
        help.setAlignmentX(LEFT_ALIGNMENT);

        JTextField cmd = new JTextField(
                "java -javaagent:" + selfJarPath() + "=out=" + config.monitorLogPath
                + " -jar server.jar");
        cmd.setEditable(false);
        cmd.setBorder(BorderFactory.createTitledBorder("挂载命令(复制到服务器启动脚本)"));
        cmd.setAlignmentX(LEFT_ALIGNMENT);

        JPanel row = new JPanel(new BorderLayout(6, 0));
        logField.setText(config.monitorLogPath);
        JButton pick = new JButton("选择日志...");
        JButton analyze = new JButton("分析");
        pick.addActionListener(e -> pickLog());
        analyze.addActionListener(e -> analyze());
        JPanel east = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        east.add(pick);
        east.add(analyze);
        row.add(new JLabel("网络日志:"), BorderLayout.WEST);
        row.add(logField, BorderLayout.CENTER);
        row.add(east, BorderLayout.EAST);
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setBorder(new EmptyBorder(6, 0, 0, 0));

        p.add(help);
        p.add(cmd);
        p.add(row);
        return p;
    }

    private void pickLog() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            logField.setText(fc.getSelectedFile().getAbsolutePath());
        }
    }

    private void analyze() {
        Path log = Path.of(logField.getText().trim());
        if (!java.nio.file.Files.exists(log)) {
            JOptionPane.showMessageDialog(this, "日志文件不存在:" + log,
                    "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }
        new SwingWorker<ScanReport, Void>() {
            @Override
            protected ScanReport doInBackground() throws Exception {
                return new ScanService(config).analyzeMonitorLog(log);
            }

            @Override
            protected void done() {
                try {
                    tableModel.setFindings(get().getFindings());
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(MonitorPanel.this,
                            "分析出错: " + ex.getMessage(), "错误", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private String selfJarPath() {
        try {
            return new File(MonitorPanel.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).getPath();
        } catch (Exception e) {
            return "Mufu_ServerGuard.jar";
        }
    }
}
