# 运行时网络监控 Agent — 实现方案

## 目标与定位

为已在生产环境运行过一段时间的服务器排查后门的**外连行为**。核心场景:用户服务器已启用可疑插件,用本工具挂载 Java Agent 监控"哪个插件连了哪个域名/IP",用运行时证据补足静态分析对**混淆/加密字符串 URL** 的盲区。

**关键边界(如实告知用户,不夸大)**:
- 只观测、不拦截(observe-only),不做防火墙。
- 只能捕获 **Java 层**(java.net / NIO / HttpClient)的外连;native 库绕过 JVM 的原生 socket **抓不到**(需 OS 层抓包,不在本方案内)。
- 仅 `-javaagent` 启动挂载,需重启服务器一次。

## 架构:单 JAR 双入口 + 三阶段

**同一个 `Mufu_ServerGuard.jar`** 承担两种角色,由启动方式决定:
- `java -jar Mufu_ServerGuard.jar ...` → 走 `Main-Class`,**静态分析模式**(现有行为)
- `java -javaagent:Mufu_ServerGuard.jar=out=xxx.jsonl -jar 服务端.jar` → 走 `Premain-Class`,**运行时网络监控模式**

manifest 同时声明 `Main-Class` 和 `Premain-Class` 即可,无需第二个 jar。

```
[阶段1 运行时采集]  服务器 JVM (-javaagent:Mufu_ServerGuard.jar)
    premain → NetHookTransformer 插桩 → hook DNS/Socket/连接出口
    → StackAttributor 抓栈归因到插件 → 写 JSONL 事件日志

[阶段2 离线归因聚合]  再次运行同一 jar 的 monitor 模式
    读 JSONL → 按插件聚合外连 → 生成 NetworkFinding

[阶段3 融合报告+AI]  复用现有 report + AI 基础设施
    NetworkFinding → ScanReport → Console/JSON/HTML + AI 评价(域名信誉判断)
```

产出**单个 JAR**:`Mufu_ServerGuard.jar`(静态分析 + monitor 模式 + Agent premain 三合一)。

## 模块设计

### A. Agent 模块(新增,打成独立 jar)

包 `org.nft_server.agent`:

1. **`NetAgent`** — Agent 入口。`premain(String args, Instrumentation inst)`:
   - 解析 agent 参数(输出日志路径、采样等,从 `-javaagent:mufu-agent.jar=out=xxx.jsonl` 传入)
   - 注册 `NetHookTransformer`
   - 初始化 `EventWriter`

2. **`NetHookTransformer implements ClassFileTransformer`** — ASM 插桩:
   - 目标 hook 点(在这些类的方法入口插入回调):
     - `java/net/InetAddress#getAllByName` / `getByName` → **拿域名**(最高价值,DNS 解析是回家第一步)
     - `java/net/Socket#connect` → 拿 IP:端口
     - `sun/nio/ch/SocketChannelImpl#connect` → NIO 连接
     - `jdk/internal/net/http/*` 或 `java/net/http/HttpClient#send` → HTTP
   - 插桩方式:方法进入时调用 `NetEventProbe.onXxx(args...)`(静态回调,ASM `AdviceAdapter` 在 `onMethodEnter` 注入)
   - 注意:hook JDK 核心类需处理**类已加载**问题 → `inst.retransformClasses()`;且这些类在 bootstrap classloader,回调类 `NetEventProbe` 必须能被它们访问 → 通过 `inst.appendToBootstrapClassLoaderSearch()` 把 probe 放进 boot classpath(Agent jar 里放一个 boot 子集,或整体 append)

3. **`NetEventProbe`** — 被插桩代码回调的静态探针(极简、无第三方依赖,避免污染目标 JVM):
   - `onResolve(String host)` / `onConnect(String host, int port)`
   - 调用 `StackAttributor` 归因,交给 `EventWriter` 落盘
   - 用 `ThreadLocal` 防重入(hook 内部又触发 hook)

4. **`StackAttributor`** — 归因:
   - `Thread.currentThread().getStackTrace()`,跳过 `java.*`/`jdk.*`/`sun.*`/agent 自身帧
   - 找到第一个"业务帧",取其类名
   - 通过该类的 `ClassLoader` 判断插件:Bukkit 的 `PluginClassLoader.getName()`/`getPlugin()`(反射调用,避免编译期依赖 Bukkit);拿不到则退化为顶层业务类名 + classloader 标识

5. **`EventWriter`** — 线程安全写 JSONL:
   - 每行一个事件:`{ts, type:"resolve|connect", host, port, plugin, topClass, thread}`
   - 手写 JSON(不引 Gson,减少对目标 JVM 的依赖污染),追加写、定期 flush
   - 去重/限流:相同 (plugin, host, port) 在窗口内合并计数,防止日志爆炸

### B. 主工具 monitor 模式(现有工程内新增)

包 `org.nft_server.monitor`:

1. **`NetworkLogReader`** — 读 JSONL(用 Gson),解析成 `NetEvent` 列表
2. **`NetworkAggregator`** — 按 `plugin` 聚合:每个插件 → 去重后的 (host, port, 次数, 首末时间)
3. **`NetworkFinding`**(或复用 `Finding` 加 source=MONITOR)— 每个"插件→目标"一条:
   - 风险启发式:私有 IP/localhost → LOW;公网 IP 无域名 → MEDIUM;可疑 TLD/裸 IP + 高频 → 升级;已知 CDN/官方(Mojang/Spigot/PaperMC/GitHub 等 allowlist)→ INFO 降噪
4. 结果并入 `ScanReport`(新增 `List<NetworkFinding>` 或复用 findings + 新 Source 枚举值 `MONITOR`)

### C. 配置(config.yml 新增 agent/monitor 段)

```yaml
monitor:
  enabled: false
  log_path: mufu-net-events.jsonl   # Agent 写、主工具读
  # 域名 allowlist(降噪:官方/常见 CDN 视为 INFO)
  allowlist:
    - "*.mojang.com"
    - "*.spigotmc.org"
    - "*.papermc.io"
    - "*.github.com"
    - "*.githubusercontent.com"
agent:
  # 生成挂载命令用:输出路径、是否 hook HTTP、栈深度上限等
  hook_http: true
  max_stack_depth: 30
```

`AppConfig` 新增对应字段读取(沿用现有 `str/bool/asMap` 辅助方法)。

### D. AI 融合

`PromptTemplates` 新增**模板 C(网络行为分析)**:输入"插件 X 连接了域名/IP 列表 + 频率",询问 AI"这些外连是否可疑(C2/数据外传/官方更新检查)、风险等级"。走现有 AiClient(mock + python 双后端);MockAiClient 加域名启发式(裸 IP、可疑 TLD、非 allowlist 公网 → 升级)。

### E. 打包(pom.xml)—— 单 JAR

现有 shade 的 `ManifestResourceTransformer` 已设 `Main-Class`。只需在同一 transformer 追加 manifest 属性:
- `Premain-Class: org.nft_server.agent.NetAgent`
- `Can-Retransform-Classes: true`
- `Can-Redefine-Classes: true`

产出仍是单个 `Mufu_ServerGuard.jar`,既能 `java -jar` 又能 `-javaagent`。

**boot classpath 问题**:hook 的是 JDK 核心类(InetAddress/Socket 在 bootstrap loader),它们要能访问回调 `NetEventProbe`。用 `inst.appendToSystemClassLoaderSearch()` 或更稳妥地在 premain 里 `inst.appendToBootstrapClassLoaderSearch(new JarFile(自身jar))`——把自身 jar 加进 boot search,使 probe 对被插桩的 JDK 类可见。自身 jar 路径通过 `NetAgent.class.getProtectionDomain().getCodeSource()` 获取。

主工具新增 `--emit-agent-cmd` 辅助:根据 config 打印出用户该加的 `-javaagent:...=out=...` 启动参数,降低使用门槛。

## 主流程整合(Main.java)

新增运行模式判断:
- 现有:静态扫描 JAR(默认)
- 新增:`monitor.enabled=true` 或 `--monitor <logfile>` → 走 `NetworkLogReader → Aggregator → 报告(+AI)`
- 两种模式产出统一的 `ScanReport`,复用现有 Console/Json/Html reporter

## 实现顺序

1. Agent 骨架:`NetAgent` premain + 空 transformer + `EventWriter` 写死一条测试事件,验证 `-javaagent` 能挂载、能写日志
2. `NetHookTransformer` + `NetEventProbe`:先 hook `InetAddress.getAllByName`(retransform 已加载类),验证能抓到域名
3. 补 `Socket.connect` / NIO / HttpClient hook
4. `StackAttributor` 归因到插件(Bukkit PluginClassLoader 反射)
5. Agent 打包(第二个 shade execution + manifest),用一个自写的最小测试程序(非真后门!)验证端到端:发起 DNS/连接 → 日志正确归因
6. 主工具 monitor 模式:Reader + Aggregator + NetworkFinding + 并入 ScanReport
7. config.yml agent/monitor 段 + AppConfig 读取
8. AI 模板 C + MockAiClient 域名启发式
9. 报告整合 + README 补充(用法、挂载命令、边界说明)

## 验证策略(不碰真后门)

写一个**自制的良性测试插件/程序**:故意 DNS 解析一个域名(如 example.com)+ 连一个公网 IP。挂 Agent 运行,确认:
- 日志抓到 resolve/connect 事件
- 归因到正确的类
- 主工具 monitor 模式聚合出"该程序 → example.com",报告+AI 正常

**绝不用真后门样本做 Agent 测试**(那会真的执行恶意代码 + 真的对外连接)。

## 诚实的风险与边界(写入 README)

- Agent 会修改目标 JVM 的 JDK 类字节码(retransform),虽只加只读回调,仍属侵入;建议先在测试服验证。
- 抓不到 native 层外连(jnic 等加固后门若用原生 socket)。
- attach 早期回家可能已错过(本方案只 -javaagent,重启后从头监控,规避此问题)。
- observe-only,不拦截;发现可疑外连后由人工/防火墙处置。
- Agent 代码尽量零依赖、防重入、限流,降低对生产服稳定性的影响,但仍建议低峰期挂载。
