# 洞见 · 学情诊断所

**把一次做错，变成一条可验证的学习证据链。**

第九届传智杯 AI WEB 网页开发挑战赛 · 国赛版  
队伍 8 · AetherPaget · 李奥捷（队长）· 林国辉 · 黄灿斌 · 指导教师 邝楚文  
省赛成绩：三等奖（晋级国赛）

> **技术栈：Vue 3 + Vite 6 + TypeScript / Spring Boot 3.4.5 + Java 21。**
>
> 本仓库是「洞见 · 学情诊断所」的**完整前后端主源代码**：`frontend/`（Vue 3 前端）、`backend/`（Spring Boot 后端），可直接按「四、快速开始」构建运行。  
> **上传说明**：本版本为 GitHub 网页单次拖拽上传版（共 100 个文件，符合 GitHub 网页单次至多 100 个文件的限制）；为控制在 100 文件内，后端测试源码、`docs/`、截图、Dockerfile 与已构建静态资源未随本版本上传，完整源码共 158 个文件（见项目完整交付包，可用 Git CLI 推送完整版）。  
> 功能实现本身没有删减：Graph-RAG、6 步证据门控工作流、5 个 Function Calling 工具、MCP 只读适配层、多模态视觉/朗读、知识闯关岛、学习电台与悬浮窗均在本源码中。

---

## 一、为什么做它

学生刷完题通常只知道“我错了”，却答不上三个问题：

1. **错在哪一层？** 是这一步算错，还是概念根本没建立？
2. **先补哪一节？** 前置关系里，哪一个是真正的断点？
3. **凭什么算会了？** 答对一次就算掌握，还是要有可核验的证据？

洞见的回答是一条闭环：

```
错题 → 召回候选知识点 → 模型在候选内诊断 → 错因假设 + 检验小题
     → 证据 2/2 才掌握 → 学习债 → 前置闭包 + 拓扑排序补课链
```

界面是**纸本档案**语言：暖纸、墨字、朱红批注、宋体标题和印章。没有霓虹渐变和玻璃拟态。

## 二、这一版做了什么

| 模块 | 实现 |
| --- | --- |
| 前端 | Vue 3.5 + Vite 6 + TypeScript，6 个视图：诊断台 / 知识谱系 / 题库 / 试卷 / 学案 / 知识闯关岛 |
| 后端 | Spring Boot 3.4.5 + Java 21，REST + SSE 流式接口 |
| 诊断 | 76 节点知识图谱先召回 10 个候选；模型只能在候选内选 `nodeId`；输出错因类型、置信度、分步订正、2–3 个假设与 1 道检验题 |
| 可解释 Graph-RAG | `RetrievalService` + `POST /api/retrieve`：关键词/同义词/题型信号召回 + 教材片段 + 先修/后继图上下文；诊断响应返回 `retrieval`（命中词、TopScore、每候选 snippets/neighbors）并在诊断意见书展示「RAG 证据」面板 |
| Agent/Workflow Trace | 诊断响应返回 `workflow`（证据门控诊断环：候选召回 → 约束解码 → 假设生成 → 检验题 → 证据门控 → 引擎兜底）和 `guardrails`；诊断意见书显示 6 步工作流条与 AI 可控性标签 |
| 多模态增强 | 视觉读题界面显示实际识别的 provider/model；诊断意见书新增浏览器语音合成「朗读诊断 / 停止朗读」，形成图像+文本+语音交互（不冒充视觉模型输出语音） |
| Function Calling 工具 | 学伴 5 个工具（`recall_nodes/get_node/get_practice/build_plan/get_evidence`）+ 最多 5 步；查证面板标题明确标注 `工具调用轨迹 · Function Calling`；SSE 保留工具输入/输出事件 |
| get_evidence 只读工具 | Agent 可读取当前学生证据（ok/n）、掌握状态（2/2 证据才算掌握）、待还债/薄弱节点；支持不传 nodeId 的薄弱摘要或传 nodeId 的单节点证据卡；只读，不写档案；典型触发：学伴被问“我现在最薄弱的是什么/我掌握了吗” |
| MCP 只读适配层 | 真正的 JSON-RPC 2.0 MCP Streamable HTTP 端点 `POST /mcp`（无状态 JSON 响应）：支持 `initialize`、`notifications/initialized`、`ping`、`tools/list`、`tools/call`；暴露 4 个知识工具（`recall_nodes/get_node/get_practice/build_plan`），复用同一 `KnowledgeToolService`，带 `readOnlyHint=true` 注解；`get_evidence` 需要请求级学生状态，仅站内 Agent 使用 |
| 假设检验 | 诊断不是一次性结论：先给假设概率，再做小题验证，证据支持/反证后更新掌握度 |
| 多轮检验 | 第一轮 probe 后可点「再检验一轮」，最多 3 轮；模型按上一轮答案生成新的判别题，schema 校验、JSON/LaTeX 容错，失败回退同节点题库；证据达到 2/2 自动收束 |
| 掌握模型 | **2 次正确证据**才算掌握；一次答对只是 50%，答错自动进错题本 |
| 学习债 | 错题按节点归档；补课链 = 前置闭包 → 拓扑深度排序 → 取前 6 步，不依赖模型，可复现 |
| 学伴 | 真流式 SSE；`recall_nodes / get_node / get_practice / build_plan` 四个工具；最多 5 步；正文和查证过程一起返回 |
| 视觉读题 | OpenAI 兼容 `image_url`；智谱 `glm-4.6v-flash` 繁忙/429 时自动回退 `glm-4.1v-thinking-flash`，并剥离思考标签后解析 JSON |
| 画图辅助 | 题库、试卷、诊断意见书都能展开「坐标纸」：函数图像、导函数、切线、关键点、可拖动的观察点 x；内置 13 道函数图数据，其余题按知识点/题干推断，也可手改表达式 |
| 多模型 | DeepSeek、通义千问、Kimi、智谱 GLM、硅基流动、OpenAI、自定义 OpenAI 兼容网关 |
| BYOK | 浏览器「密钥」弹窗；Key 只存 `localStorage`，随单次请求发送，不写仓库、不落盘 |
| 演示登录 | 打开先到纸本「卷首」本地演示登录：姓名 / 学号 / 任意 4 位以上演示密码，或一键「以演示身份进入」；密码不保存，右上角可退出；同一标签页刷新保持登录 |
| 入场与欢迎 | 首次打开 4.3 秒卷首入场动画（环形证词、印章、墨迹、进度条，可点击/ESC 跳过）；登录后 2.4 秒欢迎屏（姓名、学号、印章）再进入诊断台 |
| 今日学习悬浮窗 | 桌面默认右上悬浮（宽 286px）、小屏默认右下（避开 Tutor FAB），显示「欢迎回来，{姓名}」+「今日学习 HH:MM:SS」+ 日期/星期；支持按住任意位置自由拖动；右上角「缩小」切到 226×48 单行小条（只留见印 + 今日学习 + 计时 + 展开）；拖到左右屏幕边缘自动贴边缩到屏幕外侧，只留 36px「今日」小耳，悬停自动滑出、移开自动缩回、点击小耳回到屏内；位置/缩小/贴边状态本机保存；闯关页自动隐藏 |
| 学习电台 | 独立卡片：4 首原创循环曲（含闯关专属《破阵 · 闯关》），可点选曲目 / 上一首 / 下一首 / 播放暂停 / 音量；曲目与音量保存在本机；不塞进欢迎栏 |
| 曲目依据 | 无歌词、低刺激、稳定节奏为默认；提供「纸窗微雨」（暖 pad+电钢，72 BPM）、「雨窗静噪」（粉噪雨声，无旋律）、「晨间书房」（明亮大调，80 BPM）、「破阵 · 闯关」（104 BPM 电子鼓点 + 明亮琶音，闯关模块）四种选择；研究与个体差异提示见下 |
| 知识闯关 | 独立第 6 个视图「06 闯关」：沉浸式「知识闯关岛」深色游戏场景，隐藏学习 HUD/电台，带独立游戏顶栏；每日 5 题（3 基础 10 分 / 1 进阶 15 分 / 1 BOSS 20 分），3 颗心，默认不限时；优先从错题债、证据不足节点出题；100 分制：基础 65 + 连击 20 + 剩余生命 15，提示每题 -4；3/2/1 星；本机记录 `dongjian.challenge.v1` |
| 闯关小游戏界面 | 参考微信闯关小游戏：即点即玩、大按钮 CTA、带皇冠的「见」印章小精灵、五关 S 形地图、今日最佳/历史最高/最高星级/连续闯关、生命红心、金色得分、连击徽章、进度条、星级战报、错题债清单；纯本机运行，不引入微信登录/分享/在线排行榜 |
| 闯关正误反馈 | 答对：Canvas 礼花爆发 + 全屏「答对啦！」横幅 + 分数飘字 + 连击提示 + Web Audio 明亮上行琶音（连击越高音高越亮）；通关：礼花雨 + 过关印章 + 五音小号角/和弦；答错：选项抖动、扣心、温和下行两音；全部由 `GameView.vue` + `useSoundscape.ts` 实现 |
| 闯关与证据 | 首次且未用提示答对照常 `recordAnswer(true)` 写入 2/2 证据；用了提示答对只拿闯关分、不计证据；答错（含提示后答错）自动进错题本；闯关分独立记账，不污染掌握度 |
| 闯关音乐 | 进入「闯关」自动切到《破阵 · 闯关》（104 BPM，约 1:32，本地原创循环），游戏顶栏显示音乐芯片（播放/暂停）；保留用户原本的音乐开关状态，离开闯关自动恢复上一首学习电台曲目；也可在电台手动选择 |
| 按钮音效 | 独立顶栏「♪ 音效开/关」按钮，不和学习电台/今日学习放一起；点击为极短纸木轻触声，答对/证据入账为两声轻玻璃风铃；全部 Web Audio 实时合成 |
| 本地引擎 | 无 Key / 模型失败 / 预算用尽时自动回落：候选召回、本地诊断、题库/试卷命中、常见极限规则、出题、提示、补课路线 |
| 工程保护 | 诊断同题缓存 10 分钟；按 IP 限流；`PUBLIC_DEMO=1` 只暴露免费模型；`DEMO_DAILY_LIMIT` 单实例每日预算 |
| 数据 | 76 节点 / 78 前置边 / 40 章 / 9 条教材泳道；85 道精选题覆盖全部 76 节点；8 套结构卷共 120 题（客观 80 / 大题 40） |

### UI 动态升级

保留纸本档案配色（暖纸、墨字、朱红、宋体/等宽混排），把参考作品里的「大字、重复口号、非对称拼贴、滚动动效」翻译成更克制的档案语言：

- 顶部滚动跑马灯：证据先行 / EVIDENCE FIRST / 2/2 证据掌握 / ASK · PROBE · PROVE；
- 页头巨型描边英文、右侧竖排视图大字、纸张便签式「FIELD NOTE」、诊断台便利贴；
- 首次打开先播 4.3 秒卷首入场动画，登录后播 2.4 秒欢迎屏；6 个视图切换入场、卡片悬浮、印章旋转、按钮/选项轻位移、学伴 FAB 脉冲、滚动进度线；
- 顶部区域拆成三块：独立「今日学习」可拖动小悬浮窗（286px 宽，可「缩小」成单行小条，拖到左右边缘自动贴边缩入屏幕外侧并留 36px 小耳，悬停滑出/移开缩回）、独立「学习电台」音乐卡片（曲目切换 + 播放 + 音量）、顶栏独立的「♪ 音效开/关」；闯关页自动隐藏悬浮窗与电台；
- 学习电台：唱片旋转、播放时均衡器跳动、曲目按钮高亮、上一首/下一首/播放暂停；
- 知识闯关岛（独立导航第 6 项）：与纸本区域强反差的深色霓虹游戏舞台；首页有皇冠「见」小精灵、S 形五关地图、超大金色开始按钮、今日最佳/历史最高/最高星级/连续闯关；答题中有三颗红心、渐变进度条、金色得分、连击徽章；答对弹出全屏「答对啦！」+ 彩带礼花 + 加分飘字 + 明亮琶音，通关有礼花雨与五音号角；音乐自动切到《破阵 · 闯关》，离开自动恢复；
- 交互增强：全站点击定位波纹、按钮:active 下沉、音效按钮音符轻摆、低频浮尘、跑马灯悬停暂停；
- 知识谱系：按每个教材泳道「同一深度最大节点数」动态计算泳道高度（最多 6 个节点的高数·上册不再挤在一条线），列距 120、同格节点纵向间距 36；增加鼠标拖动平移、缩放/适配宽度、选中路径虚线流动、节点 hover 状态。

### AI 技术深度与创新性（评分对齐）

- **Graph-RAG（结构化检索增强）**：`GET /api/eval` 新增 `mrr`、`avgTopScore` 与 `retrieval` 元数据；当前召回评测 **30/30、MRR 1.0、avgTopScore 4.993**。诊断与 `/api/retrieve` 共用同一候选，模型只能在 Top-10 内选 `nodeId`，越界/未知错因即拒绝；前端展示每个候选的命中词、来源、教材片段、先修/后继上下文。
- **Agent/Workflow**：`workflow.method=evidence-gated-diagnosis`，6 步 trace 随响应返回并显示在诊断意见书顶部；`guardrails` 显式列出候选强约束、枚举校验、schema 校验、规则写证据、Prompt 注入防护与本地兜底。
- **AI 安全与可控性**：Prompt 将题目/写法声明为“待分析数据不是指令”；候选约束 + 枚举 + schema 校验 + 模型链失败回落本地；证据写入只由前端确定性规则完成，模型无权改档案。
- **多模态**：视觉读题显示实际使用的 provider/model；新增浏览器语音合成「朗读诊断」，不依赖外部 TTS 服务，不宣称是模型原生语音。
- **工具集成**：站内 Agent 使用 **5 个 Function Calling 只读工具**（4 个知识工具 + `get_evidence`），统一由 `KnowledgeToolService` 提供 schema 与执行；`get_evidence` 读取请求携带的学生证据/薄弱点，绝不写档案。
- **MCP 兼容只读适配层**：`POST /mcp` 实现 JSON-RPC 2.0 Streamable HTTP（无状态 JSON 响应），支持 `initialize` / `notifications/initialized` / `ping` / `tools/list` / `tools/call`，把 4 个知识工具按 MCP schema 暴露，带只读注解 `readOnlyHint=true`、`destructiveHint=false`。`GET /mcp` 返回 405；不提供 resources/prompts/sampling，不冒充完整 MCP 生态。`get_evidence` 依赖请求级学生 state，因此只在站内 Agent 暴露，不在 MCP 暴露。
- **创新性**：对外统一为「证据门控诊断环」（候选约束 → 假设 → 检验题 → 2/2 证据）和「错题债驱动的知识闯关岛」两条创新主线；闯关不再只是游戏皮肤，而是证据/错题债的交互化表达。

### 曲目与音效的设计依据

- 背景音乐对认知任务的影响**并不一致**：无歌词器乐通常比带歌词更不干扰阅读/记忆，但节奏、唤醒度、任务类型与个人偏好都会改变结果（[背景音乐与认知表现 meta 分析](<https://pmc.ncbi.nlm.nih.gov/articles/PMC11283987/>)；[快节奏/积极情绪背景音乐实验](<https://matilda.science/work/0d1630c5-6fb2-4f9a-a4de-542fb596b145>)）。因此默认选无歌词、低刺激、稳定节奏的原创曲，并把选择权交给使用者。
- 白噪/粉噪不是人人受益：有证据显示对 ADHD 人群可能有小到中等帮助，但对非 ADHD 人群可能略干扰（[白噪与 ADHD 的 meta 分析](<https://pmc.ncbi.nlm.nih.gov/articles/PMC9780189/>)）。所以「雨窗静噪」只是可选的第二首，不强制默认。
- 界面反馈音效应**短、轻、不重复**，不打断阅读；点击声改成约 60 ms 的纸木轻触，答对音改成两声轻玻璃风铃，替代电子“哔”声与三连音（参见 [Sounds in User Experience](<https://medium.com/@faresfarhan/sounds-in-user-experience-the-invisible-power-of-auditory-design-3eb024911385>) 的设计原则）。
- 所有曲目都是本地 numpy 合成的原创循环，无外部下载/版权依赖；生成脚本在 `frontend/scripts/`。

### 为什么迁到 Vue + Spring Boot

- **前后端彻底解耦**：Vue 只管界面与交互，Spring Boot 负责模型网关、召回、诊断、流式工具与预算；接口契约可单独测试与替换。
- **Java/Spring 生态**：后端用 Java 21 + Spring Boot 3，方便接入高校课程与企业常见技术栈；同一个 jar 同时托管前端与 `/api`，部署只需要 Java。
- **保留全部旧能力**：候选集硬约束、假设检验、2/2 证据、补课链、工具调用、视觉回退、BYOK、本地兜底、缓存/限流/免费模型保护全部迁移，并在 E2E 中逐项验证。
- **单一代码库**：本仓库保留 Vue + Spring Boot 主线源代码；迁移前的 Next.js 旧版与离线版已从本源码仓库移除，避免评审时混淆两套实现。

## 三、架构

```
┌──────────────────────────┐        JSON / SSE        ┌─────────────────────────────────────┐
│  frontend/               │  ─────────────────────▶  │  backend/  (Spring Boot 3, :3100)   │
│  Vue 3 + Vite + TS       │  ◀─────────────────────  │                                     │
│  5 views + TutorDock     │   /api/diagnose          │  Web controllers                    │
│  BYOK + localStorage     │   /api/chat (SSE)        │   → DiagnosisService                │
│  学习档案 / 补课链         │   /api/vision            │   → ChatService (tool loop + SSE)   │
└──────────────────────────┘   /api/models /health    │   → VisionService (vision fallback) │
                                 /api/eval            │   → EvalService / BudgetService      │
                                                      │   → GuardService / CacheService      │
                                                      │   → LocalEngineService (offline)     │
                                                      └───────────────┬─────────────────────┘
                                                                      │ OpenAI 兼容 /chat/completions
                                                                      ▼
                                             DeepSeek · Qwen · Kimi · Zhipu · SiliconFlow · OpenAI · Custom
```

模型平台目录与旧版一致。默认推荐智谱免费模型 `glm-4-flash-250414`；视觉默认 `glm-4.6v-flash`，备用 `glm-4.1v-thinking-flash`。`PUBLIC_DEMO=1` 时访客只能看到免费模型，即便请求体里指定付费模型也会回落到当前 Provider 的免费模型。

## 四、快速开始

环境要求：**Java 21、Maven 3.9+、Node.js 20.19+**。不需要数据库。

### 1）启动后端（端口 3100）

```powershell
cd backend
mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=3100"
```

### 2）启动前端开发服务器（端口 5173，`/api` 自动代理到 3100）

```powershell
cd frontend
npm install
npm run dev
```

首次打开会先到 **本地演示登录** 卷首页：填写姓名 / 学号 / 任意 4 位以上演示密码，或直接点「以演示身份进入」。它不连接学校账号，也不保存密码。

### 3）构建前端并打包可执行 jar

```powershell
cd frontend
npm install
npm run build        # 输出到 backend/src/main/resources/static

cd ../backend
mvn package -DskipTests   # 生成 backend/target/dongjian-server-3.0.0.jar
```

运行（只需要 Java 21）：

```powershell
java -Djava.io.tmpdir=C:\Temp\dongjian -jar backend\target\dongjian-server-3.0.0.jar --server.port=3100
```

启动后访问 <http://127.0.0.1:3100>。Windows 上若 `%TEMP%` 不可写，请把 `java.io.tmpdir` 指向一个可写目录。

### 4）部署到公网 Java 21 主机

构建后上传 `backend/target/dongjian-server-3.0.0.jar`，设置环境变量后运行：

```bash
export ZHIPU_API_KEY="..."
export PUBLIC_DEMO="1"
export DEMO_DAILY_LIMIT="300"
java -jar dongjian-server-3.0.0.jar --server.port=3100
```

> 本拖拽版不含 `docs/`、`Dockerfile`、`render.yaml`；它们都在完整交付包中（`docs/api-contract.md`、`docs/mcp.md`、`docs/deploy-java21.md`）。
## 五、配置模型

### 1）浏览器自带密钥（推荐）

页面右上角 **密钥** → 选择平台 → 粘贴 API Key。Key 只保存在本机浏览器的 `localStorage`，随每次请求发给当前服务端，不写入仓库、不落盘。

### 2）服务端环境变量

在启动进程前设置任意一个或多个：

| 平台 | 环境变量 |
| --- | --- |
| DeepSeek | `DEEPSEEK_API_KEY` |
| 通义千问 | `DASHSCOPE_API_KEY` |
| Kimi | `MOONSHOT_API_KEY` |
| 智谱 GLM | `ZHIPU_API_KEY` |
| 硅基流动 | `SILICONFLOW_API_KEY` |
| OpenAI | `OPENAI_API_KEY` |
| 自定义网关 | `LLM_BASE_URL` + `LLM_MODEL` + `LLM_API_KEY`（也兼容 `AGENT_*`） |

可选：

```text
PUBLIC_DEMO=1          只暴露免费模型（公网演示保护）
DEMO_DAILY_LIMIT=300   单实例每日真实模型调用上限（0/留空为不限）
ZHIPU_THINKING=enabled 恢复智谱 4.5/4.6/4.7 的思考模式（默认关闭以降低延迟）
```

> 公网演示时建议同时设置 `PUBLIC_DEMO=1` 和 `DEMO_DAILY_LIMIT=300`；预算计数是单实例内存态，真正的硬上限请在模型平台控制台设置消费/速率上限。

## 六、接口一览

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/health` | 服务状态、模型数量、预算、知识库统计 |
| GET | `/api/models` | Provider/Model 目录、是否已配置 Key、默认模型 |
| POST | `/api/diagnose` | 候选召回 → 模型诊断 → 归一化 → 缓存/回退 |
| POST | `/api/chat` | 学伴 SSE，支持工具调用、真流式文本、本地兜底 |
| POST | `/api/vision` | 图片读题，视觉模型链自动回退 |
| GET | `/api/eval` | 30 条标注的召回评测与本地 top-1 |

接口字段与 SSE 事件名详见完整交付包中的 `docs/api-contract.md` 与 `docs/mcp.md`（本拖拽版未包含 `docs/`）。

## 七、验证结果

开发期间已在本地 Java 21 / Node 26 / Edge 环境实测（完整版仓库包含测试源码与文档）：

- 后端 51 项测试全部通过（含 RetrievalWorkflowTest 3 项、KnowledgeToolServiceTest 3 项、McpControllerTest 7 项）
- 召回评测：`recall@10 = 30/30`，本地 top-1 `30/30`，MRR 1.0，avgTopScore 4.993
- `npm run typecheck` / `npm run build`：通过
- 真实智谱联调：
  - `/api/diagnose` → `source=model`，返回候选、错因、假设、检验题、retrieval、workflow、guardrails
  - `/api/chat` → SSE 工具事件与实时流式文本，真实模型可调用 `get_evidence`
  - `/api/vision` → 图片读题回填；视觉模型链可自动回退
- MCP：`initialize`、`notifications/initialized`、`tools/list`、`tools/call` 实测通过
- 无头 Edge 全链路回归：登录 → 诊断 → 意见书/工作流/RAG → 检验题 → 学伴 SSE → 题库 → 试卷 → 学案 → 闯关岛 → 学习电台/悬浮窗 → MCP → 响应式布局，全部通过

> 本拖拽版为 100 文件上传优化版，未包含上述测试源码；测试结果来自完整版仓库。
## 八、目录结构

```text
frontend/                    Vue 3 + Vite + TypeScript
  src/components/            6 个视图 + KeyModal + TutorDock
  src/composables/           诊断、模型、学生档案、学伴 SSE、视觉上传、学习电台/音效
  src/lib/                   knowledge / student（含 planner）/ byok 类型在 types.ts / expr / plotAid / challenge
  src/data/                  knowledge.json（85 题）+ papers.json（8 卷）
  src/styles/globals.css     纸本档案设计系统
  public/audio/              4 首原创学习电台/闯关音乐

backend/                     Spring Boot 3.4.5 + Java 21
  src/main/java/com/dongjian/
    provider/                Provider 目录、PUBLIC_DEMO 过滤、模型链、视觉链
    knowledge/               数据加载、召回 v2、Graph-RAG 检索、前置闭包与拓扑排序
    ai/                      OpenAI 兼容客户端（非流式 / SSE / tools / vision）
    service/                 诊断、学伴、知识工具、视觉、评测、预算、限流、缓存、本地引擎
    web/                     REST / SSE / MCP Controller
  src/main/resources/application.yml
  src/main/resources/data/   knowledge.json / papers.json
  pom.xml
```

## 九、完整版与 100 文件上传说明

GitHub 网页端「上传文件/拖入文件夹」单次最多 100 个文件，超过会提示 “Yowza, that’s a lot of files”。完整版仓库共 158 个文件（含 12 个测试文件、3 个 docs、23 张截图、Dockerfile/render.yaml、已构建 static、脚本等），直接拖入会失败。

- **本文件夹（新建文件夹 (4)）**：100 个文件，拖入 GitHub 网页即可一次上传；包含完整可运行前后端主源码。
- **完整版源码包（另行提供）**：158 个文件，包含全部测试、docs、截图、Dockerfile、部署配置与模块化源码；建议使用 GitHub Desktop 或 `git push` 上传，不受网页 100 文件限制。
- 本版为压缩文件数，把 `lib/byok.ts` 合并进 `composables/useByok.ts`（`ByokMap` 类型在 `types.ts`），把 `lib/planner.ts` 合并进 `lib/student.ts`；功能与完整版一致。

## 十、团队

队伍 8 · AetherPaget  
队长：李奥捷 · 队员：林国辉 / 黄灿斌 · 指导教师：邝楚文

---

**把一次做错，变成一条可验证的学习证据链。**