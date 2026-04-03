# Claude Code Java 源码阅读指南

## 一、项目概览

Claude Code Java 是一个基于 Anthropic Claude API 构建的终端 AI 编码助手。项目从 Claude Code（TypeScript）的 source map 还原代码翻译而来，采用 Java 21 实现，支持 REPL（交互式命令行）和 TUI（全屏终端 UI）两种运行模式。

### 技术栈速查

| 领域 | 技术选型 |
|------|----------|
| 语言 | Java 21（启用 Preview Features） |
| 构建 | Gradle 8.14 + Kotlin DSL |
| CLI | Picocli 4.7.5 |
| 终端 UI | Lanterna 3.1.2 + Jansi 2.4.1 |
| 响应式 | RxJava 3 / Reactor Core 3.6.4 |
| JSON | Jackson 2.17 |
| HTTP | Java HttpClient + Reactor Netty 1.1.17 |
| 函数式 | Vavr 0.10.4 |
| 原生编译 | GraalVM Native Image |

---

## 二、模块架构

项目包含 **8 个 Gradle 子模块**，依赖关系自底向上：

```
                    ┌─────┐
                    │ app │  ← 入口点
                    └──┬──┘
                       │
                    ┌──┴──┐
                    │ ui  │  ← 终端界面
                    └──┬──┘
           ┌───────┬──┴──┬──────────┐
           │       │     │          │
      ┌────┴──┐ ┌──┴──┐ │    ┌─────┴────┐
      │engine │ │cmds │ │    │ commands │
      └───┬───┘ └──┬──┘ │    └─────┬────┘
          │        │     │          │
     ┌────┴──┐     │     │          │
     │ tools ├─────┘     │          │
     └───┬───┘           │          │
         │          ┌────┴────┐     │
         ├──────────┤services ├─────┘
         │          └────┬────┘
         │               │
         └───────┬───────┘
              ┌──┴──┐
              │core │  ← 基础类型
              └─────┘
```

| 模块 | 职责 | 包路径 |
|------|------|--------|
| **core** | 类型定义、配置、工具函数 | `com.anthropic.claudecode` |
| **services** | API 客户端、认证、会话、钩子 | `com.anthropic.claudecode.services` |
| **tools** | 25+ 工具接口与实现 | `com.anthropic.claudecode.tools` |
| **engine** | 查询引擎、对话管理、上下文窗口 | `com.anthropic.claudecode.engine` |
| **commands** | 斜杠命令系统 | `com.anthropic.claudecode.commands` |
| **ui** | 终端 REPL / TUI 界面 | `com.anthropic.claudecode.ui` |
| **app** | Main 入口、CLI 参数解析 | `com.anthropic.claudecode` |
| **native** | GraalVM Native Image 配置 | — |

---

## 三、推荐阅读顺序

### 第 1 站：core — 理解基础类型（30 分钟）

这是最底层模块，没有内部依赖。**先读懂这里，后面的代码才能看得流畅。**

#### 必读文件

| 文件 | 说明 |
|------|------|
| `types/Message.java` | 密封接口，定义所有消息类型（User、Assistant、System、Progress、Attachment、Tombstone） |
| `types/ContentBlock.java` | 消息的原子内容单元（Text、Image、ToolUse、ToolResult、Thinking） |
| `types/Role.java` | 角色枚举：USER / ASSISTANT |
| `types/Tools.java` | 工具系统核心类型：ValidationResult、ToolResult、ToolInputJSONSchema、ToolProgressData |
| `types/Permission.java` | 权限模型：PermissionMode、RiskLevel、PermissionRule、权限检查结果 |
| `config/Config.java` | GlobalConfig（全局配置）、ProjectConfig（项目配置）、ModelUsage（Token 使用追踪） |

#### 关键设计要点

- **密封类型（Sealed Types）**：Message、ContentBlock 等使用 Java 密封接口 + Record 类实现类型安全多态，这是整个项目的类型基石
- **Record 类型**：大量使用 Java Record，保证不可变性

```
// 例：Message 是密封接口，所有消息类型是 Record
sealed interface Message permits User, Assistant, System, Progress, Attachment, Tombstone {
    UUID id();
    Instant timestamp();
}
```

---

### 第 2 站：services — 外部服务集成（30 分钟）

提供与外部世界的交互能力。

#### 必读文件

| 文件 | 说明 |
|------|------|
| `api/AnthropicClient.java` | HTTP 客户端，负责调用 Claude API，支持 SSE 流式响应、自动重试、Token/成本追踪 |
| `auth/AuthService.java` | API 密钥管理，优先级：环境变量 → 凭证文件 → 全局配置 |
| `session/SessionManager.java` | 会话生命周期管理（创建/恢复/持久化），存储于 `~/.claude/sessions/` |
| `hooks/HookEngine.java` | 钩子引擎，在关键节点（工具调用前后、会话启动等）执行 shell 命令 |

#### 关键设计要点

- **AnthropicClient** 使用 Java HttpClient + SSE 解析，支持流式 Token 输出
- **HookEngine** 使用 RxJava Single 在 IO 线程异步执行钩子命令

---

### 第 3 站：tools — 工具系统（45 分钟）

AI 能力的核心载体，也是代码量最大的模块之一。

#### 必读文件

| 文件 | 说明 |
|------|------|
| `Tool.java` | 工具基础接口（~162 行），定义 name/call/validateInput/checkPermissions 等方法，以及 ToolUseContext、AppState 等嵌套类型 |
| `ToolRegistry.java` | 工具注册表，按名称/别名维护工具映射，支持注册、查找、卸载 |
| `impl/BashTool.java` | 代表性实现：终端命令执行，支持持久化目录、超时、后台执行 |
| `impl/FileReadTool.java` | 代表性实现：文件读取，支持编码检测、大小限制 |
| `impl/FileEditTool.java` | 代表性实现：精确字符串替换 |

#### 全部 25 个内置工具一览

| 类别 | 工具 |
|------|------|
| 文件操作 | FileReadTool、FileEditTool、FileWriteTool、DeleteFileTool |
| 搜索发现 | GlobTool、GrepTool、ListFilesTool、ToolSearchTool |
| 终端执行 | BashTool、REPLTool |
| 网络 | WebFetchTool、WebSearchTool |
| Agent/任务 | AgentTool、TaskCreateTool、TodoWriteTool |
| 交互 | AskUserQuestionTool、EnterPlanModeTool、ExitPlanModeTool |
| 扩展 | SkillTool、LoadMcpTool、ConnectSupabaseTool |
| 其他 | NotebookEditTool、SleepTool、CheckRuntimeTool、ImageGenTool |

#### 关键设计要点

- **Tool 接口**泛型化 `Tool<I, O>`，I 为输入类型，O 为输出类型
- 每个工具自带权限检查（`checkPermissions`）和输入验证（`validateInput`）
- 工具通过特性标志控制行为：`isReadOnly()`、`isDestructive()`、`isConcurrencySafe()` 等

---

### 第 4 站：engine — 会话引擎（45 分钟）⭐ 最核心

这是整个系统的大脑，负责编排 AI 对话循环。

#### 必读文件

| 文件 | 说明 |
|------|------|
| `QueryEngine.java` | 核心引擎（~234 行），编排：消息提交 → 流式处理 → 工具检测 → 工具执行 → 下一轮 |
| `conversation/ConversationManager.java` | 对话管理器（~143 行），维护消息历史、Token 计数、压缩策略 |
| `execution/ToolExecutor.java` | 工具执行器，流程：查找→解析→验证→权限→前置钩子→执行→后置钩子 |
| `stream/StreamHandler.java` | SSE 流处理，将 API 流事件转换为结构化消息 |
| `context/ContextWindowManager.java` | 上下文窗口管理，追踪 Token 使用，触发自动压缩 |

#### 核心对话循环

```
用户输入
    ↓
ConversationManager.sendMessage()
    ↓
QueryEngine.execute()
    ├── 构建 API 请求
    ├── AnthropicClient.streamMessage() ──→ SSE 流
    ├── StreamHandler 解析流事件
    │     ├── TextDelta → 实时输出文本
    │     └── ToolUseDetected → 检测到工具调用
    ├── ToolExecutor.execute() → 执行工具
    │     ├── 权限检查
    │     ├── HookEngine → 前置钩子
    │     ├── Tool.call() → 实际执行
    │     └── HookEngine → 后置钩子
    ├── 工具结果加入消息历史
    └── 循环（最多 25 轮）直到 stop_reason=end_turn
         ↓
    返回 ConversationTurnResult
```

#### QueryEngine 事件体系

```
QueryEvent（查询事件）
  ├── QueryStarted      — 查询开始
  ├── RequestStarted    — API 请求发送
  ├── AssistantMessage   — 收到助手回复
  ├── TurnCompleted     — 单轮完成
  ├── QueryCompleted    — 整个查询完成
  └── QueryError        — 查询出错

StreamEvt（流事件）
  ├── MessageStarted
  ├── ContentBlockStarted
  ├── TextDelta
  ├── ContentBlockStopped
  └── ToolUseDetected

ToolExec（工具执行事件）
  ├── Started
  ├── Completed
  └── Progress
```

#### 上下文窗口管理参数

| 参数 | 值 | 说明 |
|------|----|------|
| 上下文窗口 | 200K tokens | 所有模型统一 |
| 最大输出（Opus） | 32K tokens | — |
| 最大输出（Sonnet） | 16K tokens | — |
| 最大输出（Haiku） | 8K tokens | — |
| 压缩阈值 | 75% | 使用超过此比例时触发压缩 |
| 接近限制 | 90% | 接近上下文极限警告 |

---

### 第 5 站：app — 入口串联（20 分钟）

看完前面的模块后，Main.java 就是把所有东西串起来的胶水代码。

#### 必读文件

| 文件 | 说明 |
|------|------|
| `Main.java` | 应用入口（~251 行），Picocli CLI，8 个阶段完成初始化并启动 |

#### 启动 8 阶段

```
Phase 1   → AuthService.getApiKey()             // 认证
Phase 1.5 → ClaudeMdParser.parse()              // 加载 CLAUDE.md 配置
Phase 2   → 初始化服务                            // API 客户端、注册表、钩子引擎、会话管理
Phase 3   → registerAllTools()                   // 注册 25+ 内置工具
Phase 4   → SessionManager.createOrResume()      // 会话管理
Phase 4.5 → ConversationManager(systemPrompt)    // 初始化对话管理器
Phase 5   → 启动运行模式:
              ├── --print → runPrintMode()       // 非交互式，输出单次回复
              ├── (default) → runReplMode()      // 控制台 REPL
              └── --tui → runTuiMode()           // 全屏 TUI
```

---

### 第 6 站（可选）：commands — 斜杠命令（15 分钟）

#### 必读文件

| 文件 | 说明 |
|------|------|
| `Command.java` | 命令接口，定义 name/description/execute，CommandContext 和 CommandResult |
| `CommandRegistry.java` | 命令注册表，预注册 15+ 个内置命令 |

#### 内置命令

- **核心命令**：/help、/clear、/cost、/compact、/init、/doctor、/memory、/model
- **高级命令**：/review、/diff、/status、/permissions、/config、/exit、/theme

---

### 第 7 站（可选）：ui — 终端界面（20 分钟）

#### 必读文件

| 文件 | 说明 |
|------|------|
| `console/ConsoleRepl.java` | 简单 REPL 实现，基于 stdin/stdout |
| `core/TerminalManager.java` | Lanterna 终端封装，RxJava 事件流 |
| `components/App.java` | TUI 根容器，管理渲染循环和屏幕切换 |

---

## 四、关键设计模式总结

| 模式 | 应用场景 | 代码位置 |
|------|----------|----------|
| **密封类型** | Message、ContentBlock、Permission 结果 | core/types/ |
| **注册表模式** | ToolRegistry、CommandRegistry | tools/、commands/ |
| **响应式流** | API 流处理、钩子执行、UI 事件 | engine/stream/、services/hooks/ |
| **策略模式** | CompactionStrategy（上下文压缩） | engine/context/ |
| **命令模式** | Command 接口与斜杠命令 | commands/ |
| **观察者模式** | QueryEvent 事件体系 | engine/QueryEngine.java |
| **Builder 模式** | MessageBuilder、SystemPromptBuilder | engine/message/、engine/prompt/ |

---

## 五、快速调试指南

### 从日志入手

项目使用 SLF4J + Logback，启动时加 `--verbose` 或 `--debug` 可开启详细日志。

### 断点建议位置

| 目的 | 断点位置 |
|------|----------|
| 观察用户输入如何进入系统 | `ConversationManager.sendMessage()` |
| 观察 API 请求构建 | `AnthropicClient.streamMessage()` |
| 观察流式响应解析 | `StreamHandler` 的处理方法 |
| 观察工具调用全流程 | `ToolExecutor.execute()` |
| 观察权限检查 | `Tool.checkPermissions()` |
| 观察上下文压缩触发 | `ContextWindowManager.shouldCompact()` |

### 配置文件位置

| 文件 | 用途 |
|------|------|
| `~/.claude/settings.json` | 全局用户配置 |
| `~/.claude/.credentials.json` | API 密钥存储 |
| `~/.claude/sessions/` | 会话持久化目录 |
| 项目根目录 `CLAUDE.md` | 项目级配置和系统提示词 |

---

## 六、扩展开发指南

### 添加新工具

1. 在 `tools/src/main/java/.../impl/` 下创建新类
2. 实现 `Tool<I, O>` 接口
3. 在 `Main.registerAllTools()` 中注册
4. 必须实现的方法：`name()`、`parseInput()`、`call()`、`description()`、`checkPermissions()`

### 添加新命令

1. 在 `commands/src/main/java/.../impl/` 下创建新类
2. 实现 `Command` 接口
3. 在 `CommandRegistry` 构造函数中注册
4. 必须实现的方法：`name()`、`description()`、`execute()`

### 添加新服务

1. 在 `services/` 模块对应子包下创建服务类
2. 在 `Main.call()` 的 Phase 2 中初始化
3. 通过构造函数注入到需要使用的组件中
