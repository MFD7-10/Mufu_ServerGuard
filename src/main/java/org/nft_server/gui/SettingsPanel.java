package org.nft_server.gui;

import org.nft_server.cli.AppConfig;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设置面板:编辑 config.yml 的常用项(AI 后端、监控 allowlist)并保存回文件。
 */
public class SettingsPanel extends JPanel {

    private final String configPath;
    private final AppConfig config;

    private final JCheckBox aiEnabled = new JCheckBox("启用 AI 研判");
    private final JComboBox<String> aiMode = new JComboBox<>(new String[]{"mock", "http"});
    private final JTextField baseUrl = new JTextField();
    private final JTextField model = new JTextField();
    private final JPasswordField apiKey = new JPasswordField();
    private final JTextArea allowlist = new JTextArea(5, 30);

    public SettingsPanel(String configPath, AppConfig config) {
        this.configPath = configPath;
        this.config = config;
        setLayout(new BorderLayout(8, 8));
        setBorder(new EmptyBorder(12, 12, 12, 12));
        add(buildForm(), BorderLayout.CENTER);
        add(buildBottom(), BorderLayout.SOUTH);
        loadFromConfig();
    }

    private JComponent buildForm() {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;
        c.gridx = 0; c.gridy = row; c.gridwidth = 2;
        form.add(aiEnabled, c);
        c.gridwidth = 1;

        row++;
        addRow(form, c, row, "后端模式:", aiMode);
        row++;
        addRow(form, c, row, "API 地址:", baseUrl);
        row++;
        addRow(form, c, row, "模型名:", model);
        row++;
        addRow(form, c, row, "API Key:", apiKey);

        row++;
        c.gridx = 0; c.gridy = row; c.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel("监控白名单:"), c);
        c.gridx = 1; c.gridy = row; c.weightx = 1;
        allowlist.setBorder(BorderFactory.createLineBorder(Color.LIGHT_GRAY));
        form.add(new JScrollPane(allowlist), c);
        return form;
    }

    private void addRow(JPanel form, GridBagConstraints c, int row, String label, JComponent field) {
        c.gridx = 0; c.gridy = row; c.weightx = 0;
        form.add(new JLabel(label), c);
        c.gridx = 1; c.gridy = row; c.weightx = 1;
        form.add(field, c);
    }

    private JComponent buildBottom() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton save = new JButton("保存到 config.yml");
        save.addActionListener(e -> save());
        JLabel hint = new JLabel("提示:API Key 留空则读环境变量 OPENAI_API_KEY");
        hint.setForeground(new Color(0x80, 0x80, 0x80));
        p.add(hint);
        p.add(save);
        return p;
    }

    private void loadFromConfig() {
        aiEnabled.setSelected(config.ai.enabled);
        aiMode.setSelectedItem(config.ai.isHttp() ? "http" : "mock");
        baseUrl.setText(config.ai.apiBase);
        model.setText(config.ai.model);
        apiKey.setText(config.ai.apiKey);
        allowlist.setText(String.join("\n", config.monitorAllowlist));
    }

    @SuppressWarnings("unchecked")
    private void save() {
        try {
            Path path = Path.of(configPath);
            Yaml yaml = new Yaml();
            // 读现有 YAML 保留其它字段;不存在则新建
            Map<String, Object> root;
            if (Files.exists(path)) {
                Object loaded;
                try (var in = Files.newInputStream(path)) {
                    loaded = yaml.load(in);
                }
                root = loaded instanceof Map ? (Map<String, Object>) loaded : new LinkedHashMap<>();
            } else {
                root = new LinkedHashMap<>();
            }

            // 更新 ai 段
            Map<String, Object> ai = root.get("ai") instanceof Map
                    ? (Map<String, Object>) root.get("ai") : new LinkedHashMap<>();
            ai.put("enabled", aiEnabled.isSelected());
            ai.put("mode", (String) aiMode.getSelectedItem());
            ai.put("base_url", baseUrl.getText().trim());
            ai.put("model", model.getText().trim());
            ai.put("api_key", new String(apiKey.getPassword()));
            root.put("ai", ai);

            // 更新 monitor.allowlist
            Map<String, Object> monitor = root.get("monitor") instanceof Map
                    ? (Map<String, Object>) root.get("monitor") : new LinkedHashMap<>();
            List<String> list = new java.util.ArrayList<>();
            for (String line : allowlist.getText().split("\n")) {
                if (!line.isBlank()) {
                    list.add(line.trim());
                }
            }
            monitor.put("allowlist", list);
            root.put("monitor", monitor);

            // 写回(块状风格,便于人读)
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setPrettyFlow(true);
            try (Writer w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                new Yaml(opts).dump(root, w);
            }

            // 同步内存中的 config
            config.ai.enabled = aiEnabled.isSelected();
            config.ai.mode = (String) aiMode.getSelectedItem();
            config.ai.apiBase = baseUrl.getText().trim();
            config.ai.model = model.getText().trim();
            config.ai.apiKey = new String(apiKey.getPassword());

            JOptionPane.showMessageDialog(this, "已保存到 " + configPath,
                    "成功", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "保存失败: " + ex.getMessage(),
                    "错误", JOptionPane.ERROR_MESSAGE);
        }
    }
}
