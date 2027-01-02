# 测试基线与验收表

[开发需求](REQUIREMENTS.md) · [开发计划](ROADMAP.md) · [交接手册](HANDOFF.md) · [试用说明](../../STUDIO-ZH.md)

## 1. 哪些已经验证

下表只记录 [2bf738c](https://github.com/lijinhan/openpnp/commit/2bf738c86b6f28aa5d353e232a5c1aebc73d2add) 对应的测试。运行环境为 GitHub 托管的 Windows 和 Linux 测试机。Windows 使用 JDK 17、独立空配置、`NullDriver` 和模拟相机。没有连接实体贴片机。

| 验证项 | 范围与结果 |
| --- | --- |
| 原始对照 | [OpenPnP 2.6 全套测试](https://github.com/lijinhan/openpnp/actions/runs/53073715782)通过 |
| 分支全量回归 | [Linux Maven 测试](https://github.com/lijinhan/openpnp/actions/runs/53075384439)在 Java 11、17、19 通过。上游发布步骤在 fork 上跳过 |
| Windows 专项 | [Windows 与 Rust 工作流](https://github.com/lijinhan/openpnp/actions/runs/53075384430)通过。25 项专项测试，另以中文区域设置重跑其中 6 项 |
| 界面运行 | 6 次实际打开 Swing 窗口。检查查找、中文任务、切换页面、横向可见性及 5 个未知轴值。两个模式首次运行均遍历可用标签并扫描全部 8 个阶段 |
| 启动比较 | 另启动 6 次打包程序，使用同一探针对原版和 Studio 计时，结果见下文 |
| Rust | Windows 上 5 个离线测试通过并编译汇总工具。未替换主程序启动逻辑 |
| 未验证 | 实际 Windows 安装版与个人配置、物理相机枚举、串口断连恢复、取放精度、完整作业、所有弹窗与插件、连续三维同步 |

**历史异常**。中间提交 `a7659b0` 曾在 Java 19 的 [ScriptingTest 并发测试](https://github.com/lijinhan/openpnp/actions/runs/53073985771)中出现线程 `py3` 未返回预期结果。[下一轮](https://github.com/lijinhan/openpnp/actions/runs/53074891430)及本基线通过，根因未确定。若复现，保留 JDK、失败线程和测试报告，单独重跑 `mvn -B -ntp "-Dtest=ScriptingTest" test` 并对照原版，勿删除断言。

### 中文任务检查的实际范围

| 阶段 | Welcome | Connect | Basics | Kinematics | Vision | Calibration | Production | Advanced |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 分支普通模式 | 2 | 5 | 9 | 17 | 29 | 30 | 31 | 34 |
| Studio 模式 | 2 | 5 | 9 | 17 | 29 | 30 | 31 | 34 |

表中为模拟器各阶段当次显示行数，包含跨阶段重复项和阶段完成行。脚本检查任务和非空方案包含汉字且没有指定的缺失资源标记。混合英文、术语准确性、HTML 排版和硬件条件分支仍需人工检查。436 个新增文案键与 28 个更新项不能折算成任务数量。

## 2. 启动性能记录

下列两组实验的起点、终点和对照对象不同。每次均是独立 JVM，使用新建的中文模拟器配置。单位为毫秒，分段结果按毫秒取整或保留一位小数。

### 对照一 · 打包版窗口打开

[WindowProbeRun](../../tools/gui-smoke/WindowProbeRun.java) 使用相同的 [Java 探针](../../tools/startup-probe/StartupProbe.java)，从探针开始计至主窗口打开事件，含测试入口和配置隔离开销。顺序为原版、Studio、Studio、原版、原版、Studio。

| 版本与报告文件 | 第一次 | 第二次 | 第三次 | 中位数 |
| --- | ---: | ---: | ---: | ---: |
| 原版 2.6 · `startup-1-*.txt` | 3578 | 3259 | 3048 | 3259 |
| Studio · `startup-2-*.txt` | 3462 | 3477 | 3671 | 3477 |

这组数据中 Studio 的中位数高 218 毫秒，约 6.7%。每组仅 3 次，可能受缓存和调度影响。还不能判断差异是否稳定，也无法得出现场电脑的启动瓶颈。

### 对照二 · 同一分支的首帧

[StudioSmoke](../../tools/gui-smoke/StudioSmoke.java) 从 Java 入口计时至主窗口首次绘制返回。`baseline` 指同一分支关闭 Studio 主题和自动打开三维页，`studio` 则开启两者。

| 模式与报告文件 | 第一次 | 第二次 | 第三次 | 中位数 |
| --- | ---: | ---: | ---: | ---: |
| 普通 · `baseline-*-timing.log` | 6400 | 3075 | 3382 | 3382 |
| Studio · `studio-*-timing.log` | 3438 | 3121 | 3540 | 3438 |

| 主要阶段 | 普通模式中位数 | Studio 中位数 | 解释 |
| --- | ---: | ---: | --- |
| `config.machine` | 999.5 | 1002.5 | 机器配置反序列化、对象创建及回调，需继续细分 |
| `frame.paintEntered` | 475.1 | 481.8 | 启动脚本返回至首次进入绘制，含事件队列等待 |
| `frame.libraries` | 396.8 | 376.8 | 拼板、单板、元件库和封装库面板初始化 |
| `frame.firstPaint` | 231.4 | 188.3 | 首次绘制本身 |
| `frame.issues` | 45.8 | 59.0 | 创建问题与解决方案面板 |

计时行的 `delta_us` 为相邻标记的微秒差，`total_us` 为累计微秒数。单项中位数不能直接相加。约 5 秒后的自动查找由定时任务调度，不能当成阻塞首帧的 5 秒。样本中 `config.machine` 最耗时，不能据此归因于 XML 文件读写、Java 语言或某一具体相机。

## 3. 如何复测

在软件仓库根目录、独立测试环境中执行。构建 Windows 软件包见[交接手册](HANDOFF.md)。下列命令分别对应全套 Java 测试、中文专项复测和可选的 Rust 模块。

```powershell
mvn -B -ntp test
mvn -B -ntp "-Dfile.encoding=UTF-8" "-Duser.language=zh" "-Duser.country=CN" "-Dtest=IssueTextTest" test
cargo test --offline --manifest-path tools/startup-summary/Cargo.toml
cargo build --release --offline --manifest-path tools/startup-summary/Cargo.toml
```

- [全量工作流](../../.github/workflows/build_and_deploy.yml)运行 Maven 测试。[Windows 工作流](../../.github/workflows/studio.yml)仅在指定 fork 运行，支持开发分支推送及手动触发。专项测试筛选 6 个类，不能替代全量测试。
- `StudioSmoke` 和 `WindowProbeRun` 会使用临时用户偏好并限制在 GitHub Windows 测试机执行。不应在个人电脑上绕过其环境检查。现场使用[独立探针](../../tools/startup-probe/README.md)，记录首轮和后续启动，标注配置、弹窗、脚本及设备连接情况。
- 工作流产物保留 14 天。`studio-verification` 包含界面截图、计时与测试报告，`OpenPnP-2.6-Studio-Windows` 包含启动脚本、JAR 和依赖，`startup-summary-Windows` 包含 Rust 工具。若产物到期，在独立分支按对应提交重建并记录新的运行编号。

## 4. 下一轮人工验收表

复制本表建立新的测试记录。每行填「通过、失败、受阻、未测」及证据，不得沿用上一轮结论。涉及实际运动的验证须由现场人员按既有设备操作规程组织。以下列出验收目标，不提供运动指令。

| 需求 | 场景及预期结果 | 当前人工验收 |
| --- | --- | --- |
| CN-01 / CN-03 | 逐阶段核对任务、详情、确认与错误提示。主次基准、相机方向、吸嘴编号、数值与单位无歧义，长文可完整阅读 | 待测 |
| CN-02 | 隔离模拟器中记录已解决和已忽略项目，切换语言、重启、重新查找。核对原版状态差异及重新打开行为 | 待测 |
| UI-01 | 窄窗口与常用显示缩放下测试键盘、提示、禁用状态、故障文字、焦点顺序、任务返回及取消操作 | 待测 |
| PERF-01 | 用现场安装版和相同配置重复测量，区分首次、后续、弹窗等待和首次可操作时间 | 待测 |
| VIEW-01 / VIEW-02 | 核对冷启动、未回零、可信回报、移动、过期、断连、重连与错误恢复。未知时不得保留机头或五轴读数 | 实机待测 |
| TRAY-01 / TRAY-02 | 保存再载入四种物件，核对两点定位结果。确认忙碌、过期和位置不一致时拒绝取点。比对飞达、标定及取料点未被标注修改 | 实机待测 |
| QA-01 | 对照原版验证作业导入、配置读写、回零与校准、识别、取放、暂停恢复、异常中止、作业完成和回退。记录原配置及插件版本差异 | 实机待测 |

每轮附上提交、系统与 JDK、设备及固件版本、配置来源、输入样本、预期与实测、复现步骤、截图或日志索引、遗留风险和复测结论。对外提交前先移除私有路径、设备标识、客户板图和配置内容。

## 5. 新增回归场景

本轮在 Linux、JDK 17、隔离模拟器中执行。新增自动检查覆盖中文资源对照、跨语言历史任务、重复确认、重新回零后拒绝旧点、相机忙与回报更换、双吸嘴联动、分格盘兼容和截断布局。完整构建状态请按具体提交查询 Actions。对应旧版的时间不能作为本版的实测。

用独立目录分别载入原厂 v4.1.0 和硬件 fork 的 `64cf68d` 配置副本。原厂模板底部相机 XY 为 (218.151, 151.439) mm，主片为 (217.287, 196.534) mm，次片未设置。fork 的相机为 (38.376, 154.632) mm，两片 Y 为 110.042 和 109.892 mm，均在相机的同一侧。后者应提示布局不符并隐藏动态部件。两套模板都不能代替现场标定。

离屏性能复测使用 `tools/gui-smoke/SceneBenchmark.java`，用相同 JDK 在两个版本分别编译。先预热 35 帧，采样 100 帧，每五帧隐藏机头，输出中位数、P95 和 RGB 校验值。校验只在字体、渲染环境相同的情况下可比。该工具不会加载硬件配置。

```powershell
javac -encoding UTF-8 -cp "target/classes;target/lib/*" -d target/bench tools/gui-smoke/SceneBenchmark.java
java -cp "target/bench;target/classes;target/lib/*" org.openpnp.gui.twin.SceneBenchmark
```

## 6. 主页面与切换语言

- 开发基线 [a08d95f6](https://github.com/lijinhan/openpnp/commit/a08d95f69142f5fbabf38ff7ca115e076b0c2b6e) 的 [Linux 回归](https://github.com/lijinhan/openpnp/actions/runs/53124952995) 与 [Windows 和 Rust 验证](https://github.com/lijinhan/openpnp/actions/runs/53124952922) 均成功。后续修改须按对应提交重新查询。
- 对照更改前后的 1560 × 960 模拟器截图，任务列表恢复可见，飞达优先级和供料方式使用中文。1040 × 748 隔离桌面走查 11 个主标签，检查拼板页列表、调试筛选和帮助入口。技术名保留在对象提示中。未遍历现场插件。
- 在三个独立 JVM 中使用同一临时配置、独立偏好和 NullDriver。中文首次查找，在模型中忽略欢迎阶段、记录机头任务已解决，保存后改用英语，重新查找得到 Dismissed 与 Solved。重新打开并清除解决标记，保存再切回中文，均为 Open。仅验证状态持久化，没有执行设备配置动作。
- 追加机头对象名称、选项枚举、配置变化失效测试。Windows 窗口测试增加任务、拼板、单板及调试页上下分栏断言和额外的主页面截图。保留全部原测试。

## 新增验证项（基线 f9f9aa56）

Linux Java 17 开发时专项 41 项及简体中文重跑 11 项通过。StartupAssetsTest 逐像素比较 7002 × 4000 内置图，检查自定义资源和回退。CadAssemblyTest 检查部件和坏数据，MachineSceneTest 复核隐藏策略。StudioTranslationTest 检查中文键及英文回退。使用隔离模拟器打开欢迎页和相机菜单。发布时另外核对最终提交的全回归、Windows 截图和原始探针数据。

Windows 比较顺序轮换，1 为上游 5bd404cf，2 为当前版，3 为上一版 f9f9aa56。使用独立空目录，每版三次。仅可在同一轮、同一计时口径比较。不得据此推断真实驱动、用户脚本及电脑冷启动表现。

### 第二批向导与启动器检查

- 9d730a4a 在 Windows 首批 40 项通过后，第二次 Maven 校验扫描到 target 内自动生成的 CRLF 文件。改用独立资源复制任务，仅打包根目录说明与版本文件，保留源文件检查。离线从总装重建的网格 SHA-256 与随包文件一致。
- 针对复位前提、相机与吸嘴移动方向、安全 Z 警告和径向采样参数补充断言。测试只验证文字和参数，不执行校准动作。
- Windows 流程实际调用 Start-Simulator.cmd。仅测试时加载的检查程序确认临时目录、示例文件与停用的 NullDriver，打开主窗口后结束。它不包含在试用包中。生产配置和物理设备均不参与。

Windows 启动器测试须先观察并关闭主窗口构造期间出现的一次性欢迎页。其他弹窗、重复欢迎页、未出现欢迎页或未打开主窗口均为失败。此处理仅用于测试。开发时另在隔离桌面打开感兴趣区域向导、进入下一步并取消，再打开 Z 坐标估算向导并取消，验证未启用设备。

## 局域网验证

开发时 Java 17 专项共 24 项通过，含 TLS 真实握手、子网过滤、配对码和会话过期、重复登录、只读限制、跨来源拒绝、端口占用、非法参数、布局版本冲突与本机编辑保护。Windows 验证加入同一套网络测试及开机快捷方式的创建、目标路径和移除。启动探针 3 号基准更新为 b234e50d。

Linux 隔离桌面、NullDriver、Chromium 实测 127.0.0.1:18443，完成首次启用、配对、载入、切换任务页、俯视、物件增删改、保存、断开和重启配对。首次重启测试发现打开设置时序会影响地址选择，改为先载入保存的网卡配置再允许用户选择。复测恢复指定端口、载入已保存物件及关闭访问。现场还需验证 Windows 登录、第二台电脑或手机、实际网卡和防火墙。不得将本机回环验证写成两台设备实测。

## 2027-01-02 · 生产准备

在上一个试用提交 `80159027` 的基础上开发。下列为本轮新增记录，不替换既有测试基线。

| 场景 | 本地证据及复测方法 |
| --- | --- |
| 文件、备料和目录 | Linux Java 17 执行 `mvn test` 时 ProductionPlanTest 14 项通过，覆盖编码与单位、中心坐标、贴装面、规格冲突、损坏或过期文件、重复占用、商城精确匹配和危险链接 |
| 实际 Swing 窗口 | 在一次性配置中以 NullDriver 执行 `tools/gui-smoke/ProductionSmoke.java`。检查宽屏和窄屏入口、练习限制、缺料、库存排序与筛选、旧确认失效、单板页交接。内置样例作为独立两表读回 6 个贴片位号，排除 2 个人工位号。逐个断言编号、元件、X/Y、角度和板面 |
| 第二套表格 | 同一程序增加两个文件参数，使用 PCB 仓库 D06 的 BOM.csv 与 CPL.csv。原导入器读回 3 个贴片位号，2 个人工位号仅计入备料。未用真实库存或生产配置 |
| 商城 | Java 手动查询 C23186 命中 0603WAF5101T5E、5 档参考价和手册链接。单次联网记录不保证接口可用性、未来价格或实物兼容性 |
| 持续集成 | Windows 工作流新增 ProductionPlanTest 和 ProductionSmoke，截图为 gui-results/prep-*.png。以当前提交的 GitHub Actions 结论和包内 Report.md 核对全量回归、Windows 与启动样本 |

在隔离测试账户运行图形测试。构建后，参照 `.github/workflows/studio.yml` 的生产向导步骤编译并启动。首个参数为截图目录，可选后两项为自有的 BOM 和坐标文件路径。通用回归使用内置样例，外部复测样本需要物料编号，脚本以模拟数量和库位建立测试库存。请勿把私有文件、配置或截图上传到 CI。

仍需在目标电脑验证系统缩放、扫码枪格式及网络。实机首件需单独核实正反面、封装、吸嘴、供料、校准、原点、角度和高度。以上结果没有覆盖真实贴放精度或安全联锁。

## 取料辅助专项验证

本地 Linux Java 17 回归中 PickAssistTest 12 项通过。模拟器实际 Swing 窗口覆盖六组练习、编辑撤销旧结论、重置、三次相机回调和生产向导回读。测试时机器保持未启用。初轮整数图像匹配受相邻像素插值偏移，已保留原测试并修正精确匹配路径。

FixtureBuilder 生成 100 张几何规则的正常图和 20 张中心空穴图。score 实测正常命中 100、漏检 0、空穴误选 0。另用 12 对合成图验证匹配、标尺与高度插值，得到预设的 10.8 mm。合成图不构成真实镜头精度、危险拒绝能力或贴装良率证据。最终工作流、全量结果和包内复测详见对应提交的 Actions 和随包报告。

现场按 [PICK-FIELD](PICK-FIELD.md) 执行，使用 [PICK-ENGINEERING](PICK-ENGINEERING.md) 的独立标注规约。缺失实物、位移量具、料台、真空传感器数据或联锁依据时只进行离线测试。
