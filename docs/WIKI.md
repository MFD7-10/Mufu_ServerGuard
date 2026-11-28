# Mufu_ServerGuard Wiki

Minecraft 插件后门检测工具。开源、免费、本地运行,不含遥测。

---

## 目录

- [安装与运行](#安装与运行)
- [图形界面](#图形界面)
- [命令行](#命令行)
- [运行时网络监控](#运行时网络监控)
- [配置说明](#配置说明)
- [接入 AI](#接入-ai)
- [读懂报告](#读懂报告)
- [检测能力与边界](#检测能力与边界)
- [常见问题](#常见问题)

---

## 安装与运行

需要 **JDK 21 或更高**。

从源码构建:

```bash
mvn clean package
# 产物:target/Mufu_ServerGuard.jar
```

拿到 `Mufu_ServerGuard.jar` 后直接运行即可。首次运行会在 jar 同目录自动生成 `config.yml`。

- **双击 jar** 或 **无参运行** → 打开图形界面
- **带参数运行** → 命令行模式

---

## 图形界面

无参运行 `java -jar Mufu_ServerGuard.jar` 打开。三个页签:

| 页签 | 用途 |
|------|------|
| 插件扫描 | 选插件文件或目录 → 扫描 → 彩色结果表,双击某行看完整证据和 AI 研判 |
| 运行时监控 | 生成挂载命令、选网络日志分析 |
| 设置 | 编辑 AI 配置、监控白名单,保存回 `config.yml` |

界面的颜色和中文由程序渲染,不受终端编码影响。

---

## 命令行

```bash
# 扫描单个插件
java -jar Mufu_ServerGuard.jar plugin.jar

# 扫描多个
java -jar Mufu_ServerGuard.jar a.jar b.jar c.jar

# 扫描整个目录(自动展开所有 .jar,默认递归子目录)
java -jar Mufu_ServerGuard.jar plugins/

# 指定配置文件
java -jar Mufu_ServerGuard.jar --config /path/to/config.yml plugin.jar

# 有显示环境但想强制命令行(不弹界面)
java -jar Mufu_ServerGuard.jar --nogui plugin.jar
```

也可以把路径写进 `config.yml` 的 `scan.jars`,然后直接运行。命令行传入的路径会追加到配置列表之后。

**退出码**:发现 HIGH 或 CRITICAL 返回 `1`,否则 `0`,方便接入 CI 或脚本。

---

## 运行时网络监控

用于排查**已经在运行**的服务器上,某个插件是否在偷偷联网。静态扫描看不穿加密的 URL 字符串,但插件真正联网时必须先解析域名,这一步会暴露目标。

```bash
# 1) 作为 -javaagent 挂到服务器启动命令上(需重启一次服务器)
java -javaagent:Mufu_ServerGuard.jar=out=mufu-net-events.jsonl -jar server.jar

# 2) 运行一段时间后,分析采集到的日志
java -jar Mufu_ServerGuard.jar --monitor mufu-net-events.jsonl
```

原理:Agent 通过字节码插桩 hook DNS 解析和 socket 连接,每次外连时抓调用栈、归因到具体插件,写进日志。分析时按插件聚合,官方源自动降噪,裸公网 IP、可疑动态域名重点标出。

图形界面的「运行时监控」页签也能完成同样操作。

---

## 配置说明

配置在 `config.yml`,与 jar 同目录,首次运行自动释放。

```yaml
scan:
  jars: []            # 待扫描的 JAR 或目录列表
  format: console     # 报告格式:console | json | html
  out: ""             # json/html 报告的输出文件路径
  recursive: true     # 展开目录时是否递归子目录

ai:
  enabled: true
  mode: mock          # mock=离线本地判定;http=调用大模型
  base_url: https://api.openai.com/v1
  model: gpt-4o-mini
  api_key: ""         # 留空则读环境变量 OPENAI_API_KEY

monitor:
  allowlist:          # 网络监控白名单,命中的目标降噪为信息级
    - "*.mojang.com"
    - "*.papermc.io"
    - "*.github.com"
```

---

## 接入 AI

AI 是**可选增强**,对静态规则命中的可疑点做二次语义研判。

- `mode: mock`(默认):完全离线,靠内置规则判定,**工具零外连**。
- `mode: http`:调用任意 OpenAI 兼容接口。

```yaml
ai:
  enabled: true
  mode: http
  base_url: https://api.deepseek.com   # 各家 OpenAI 兼容地址
  model: deepseek-chat
```

```bash
export OPENAI_API_KEY=sk-xxxx
java -jar Mufu_ServerGuard.jar plugins/
```

本地大模型(Ollama)示例:`base_url: http://localhost:11434/v1`,`model: qwen2.5-coder`,`api_key` 留空。

> API Key 建议放环境变量,不要写进配置文件以免泄露。

---

## 读懂报告

每条发现包含:

- **风险等级**:信息 / 低危 / 中危 / 高危 / 严重
- **类别**:提权、命令注入、网络外连、反射调用、本地库加载、已加固·不可分析等
- **位置**:类 / 方法 / 行号
- **证据**:命中的具体调用或行为描述

报告结尾给出**总体裁决**(取最高风险)。若接入了 AI,还会附上对可疑点的研判结论和解释。

---

## 检测能力与边界

**能检测**

- 事件处理器里偷偷提权(`setOp`)、改游戏模式、给权限
- 「临时提权 → 执行命令 → 恢复」这类掩盖手法
- 以控制台身份执行可控命令的命令注入后门
- 过程间追踪:恶意调用藏进私有方法也能沿调用链追出来
- 文件、网络、进程、反射、Unsafe、native 库加载等危险资源访问
- 动态定义类等规避手段,以及 jnic 等加固器指纹

**边界(务必了解)**

- 静态分析存在漏报和被绕过的可能,工具是提高门槛、给出线索,不是"报安全就绝对安全"。
- 对 native 加固的插件,任何字节码扫描器都无法判断善恶(合法插件也用加固防破解),工具只如实标注"已加固、静态分析不了",判断交给你。
- 报告里的"严重"是"命中高危手法",不等于实锤后门,加固/native 相关结论需人工或沙箱确认。
- 运行时监控只记录不拦截,且只能捕获 Java 层外连;走原生 socket 的 native 后门抓不到(需操作系统层抓包)。

工具本身除了你主动配置的 AI 接口调用,不做任何其它网络连接。

---

## 常见问题

**Q:控制台输出乱码?**
A:用图形界面即可完全避免。命令行下若中文乱码,是终端编码问题,可在 `config.yml` 设 `scan.console_encoding: GBK`(传统 Windows cmd)或改用支持 UTF-8 的终端。

**Q:双击 jar 没反应?**
A:确认已安装 JDK 21+,且 `.jar` 关联到了 java。也可在命令行 `java -jar Mufu_ServerGuard.jar` 运行看报错。

**Q:扫描报了一堆 gson / 标准库的告警?**
A:本工具关注插件的实际危险行为,不会因为用了某个库就告警。若确有误报,欢迎反馈。

**Q:挂载 Agent 后服务器起不来?**
A:先在测试服验证。建议低峰期挂载。若报依赖冲突,请反馈服务端类型和版本。

**Q:能保证查出所有后门吗?**
A:不能。见上面的「边界」。工具是辅助排查手段,高风险插件仍需结合人工审计。

---

## 参与贡献

检测规则是数据驱动的,容易扩展:

- 新增危险 API:`secman/DangerousCallTable.java`
- 新增关注的状态改动:`inject/InjectSignatures.java`
- 新增加固器指纹:`secman/PackerSignature.java`

欢迎提 PR 补充规则。社区共同维护的规则库,比任何单点努力都更能跟上新型后门。
