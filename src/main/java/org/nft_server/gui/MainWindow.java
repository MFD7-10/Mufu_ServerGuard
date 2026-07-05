package org.nft_server.gui;

import org.nft_server.cli.AppConfig;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;
import java.nio.file.Path;

/**
 * 图形界面主窗口。无参启动 jar 时打开(见 {@code Main})。
 *
 * 界面用 Swing 自绘,颜色与中文由程序渲染,不受终端编码/ANSI 支持影响
 * ——从根本上避免命令行下的乱码问题。
 */
public class MainWindow extends JFrame {

    private final AppConfig config;
    private final String configPath;

    private MainWindow(String configPath, AppConfig config) {
        this.configPath = configPath;
        this.config = config;

        setTitle("Mufu_ServerGuard —— Minecraft 插件后门检测");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(920, 640);
        setLocationRelativeTo(null);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("  插件扫描  ", new ScanPanel(config));
        tabs.addTab("  运行时监控  ", new MonitorPanel(config));
        tabs.addTab("  设置  ", new SettingsPanel(configPath, config));

        JLabel footer = new JLabel("本地运行 · 开源免费 · 除你配置的 AI 接口外不做任何网络连接 · 倒卖死妈 · 作者QQ:694936723");
        footer.setBorder(new EmptyBorder(4, 10, 4, 10));
        footer.setForeground(new java.awt.Color(0x80, 0x80, 0x80));

        add(tabs, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
    }

    /** 在 EDT 上初始化外观并打开窗口。 */
    public static void launch() {
        // 系统原生外观,更贴合平台
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        // 统一中文字体,避免方块/缺字
        applyChineseFont();

        // 加载配置(失败不阻断,用默认)
        String configPath = AppConfig.resolveDefaultConfig();
        AppConfig cfg;
        try {
            cfg = AppConfig.load(Path.of(configPath));
        } catch (Exception e) {
            cfg = new AppConfig();
        }
        final AppConfig fcfg = cfg;

        SwingUtilities.invokeLater(() -> new MainWindow(configPath, fcfg).setVisible(true));
    }

    /** 为所有 Swing 组件设置一个包含中文的字体。 */
    private static void applyChineseFont() {
        Font font = new Font("Microsoft YaHei", Font.PLAIN, 13);
        if (!font.getFamily().contains("YaHei")) {
            font = new Font("SansSerif", Font.PLAIN, 13); // 回退
        }
        for (String key : new String[]{
                "Label.font", "Button.font", "Table.font", "TableHeader.font",
                "TabbedPane.font", "TextField.font", "TextArea.font", "PasswordField.font",
                "ComboBox.font", "CheckBox.font", "TitledBorder.font", "List.font",
                "OptionPane.font", "OptionPane.messageFont"}) {
            UIManager.put(key, font);
        }
    }
}
