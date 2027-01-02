# LumenPnP 中文工作台开发交接手册

[需求与边界](REQUIREMENTS.md) · [后续计划](ROADMAP.md) · [验证与验收](VERIFICATION.md) · [试用说明](../../STUDIO-ZH.md)

**交接基线为 2027-01-01 的试验版。** 首先用空白模拟器验证中文任务与位置隐藏。实机连续跟随、生产验证、全界面改版和全面 Rust 迁移仍未完成。现有自动化通过记录只适用于对应的提交和环境。

## 1. 确定仓库和版本

| 用途 | 位置 |
| --- | --- |
| 二次开发 | [lijinhan/openpnp](https://github.com/lijinhan/openpnp/tree/studio/lumenpnp-v41-zh) 的 `studio/lumenpnp-v41-zh` 分支 |
| 本次验证的软件 | [2bf738c86b6f28aa5d353e232a5c1aebc73d2add](https://github.com/lijinhan/openpnp/commit/2bf738c86b6f28aa5d353e232a5c1aebc73d2add) |
| 对照版 | [OpenPnP 2.6 · 5bd404c](https://github.com/lijinhan/openpnp/commit/5bd404cfc70f34103a3ca0fbb6b50c2b465f407c) · [查看软件差异](https://github.com/lijinhan/openpnp/compare/5bd404cfc70f34103a3ca0fbb6b50c2b465f407c...2bf738c86b6f28aa5d353e232a5c1aebc73d2add) |
| 设备资料 | [lijinhan/lumenpnp](https://github.com/lijinhan/lumenpnp) 存放硬件设计。对照 [v4.1.0 机器模板](https://github.com/opulo-inc/lumenpnp/blob/v4.1.0/openpnp/machine.xml)及[总装](https://github.com/opulo-inc/lumenpnp/blob/v4.1.0/pnp/cad/assembly.FCStd)，保留现场校准值 |

上位机 2.6 与设备 4.1 分别编号。开发从软件分支开始。复现实验时锁定上表的完整提交，分支头可能已包含后续文档或代码。

## 2. 在 Windows 上从源码启动

准备 Git、JDK 17、Maven，确保 `mvn -version` 显示正在使用 JDK 17。首次构建需要下载依赖。构建插件会读取 Git 修订号，请使用 Git 克隆。在 PowerShell 中逐段运行，任何命令报错先停止并检查输出。

```powershell
git clone --branch studio/lumenpnp-v41-zh https://github.com/lijinhan/openpnp.git openpnp-studio
Set-Location openpnp-studio
git status --short --branch
git rev-parse HEAD
java -version
mvn -version
```

如要严格复现本次软件测试，可在克隆后单独执行 `git switch --detach 2bf738c86b6f28aa5d353e232a5c1aebc73d2add`。继续开发前用 `git switch studio/lumenpnp-v41-zh` 返回分支。旧提交未包含本次交接文档。

```powershell
mvn -B -ntp "-Dfile.encoding=UTF-8" clean package
if ($LASTEXITCODE -ne 0) { throw "OpenPnP 构建或测试失败" }
Copy-Item tools/Studio.cmd target/Studio.cmd
Get-Item target/Studio.cmd, target/openpnp-gui-*.jar, target/lib
.\target\Studio.cmd
```

已取得 Windows 构建包时，完整解压，保留 `Studio.cmd`、主 JAR 和 `lib` 的相对位置，直接运行脚本。不要双击主 JAR，否则会绕开脚本指定的配置目录、语言和启动参数。Rust 仅用于可选工具。

### 首次启动检查

1. 先退出其他 OpenPnP 实例。确认 `%USERPROFILE%\.openpnp2-studio-v41` 是全新的空目录或已知的模拟器配置。若目录已有真实配置，先留存备份，在独立测试用户下进行验证。
2. 打开「问题与解决方案」，等待首次自动查找，再手动查找。确认任务、方案和状态列可读，记录缺失翻译和截断。仅在隔离模拟器内验证会改变配置的动作。
3. 在窗口菜单打开「3D · LumenPnP 4.1」。默认模拟驱动可能提示「当前配置不受支持」。此时台面可见、机头隐藏、五轴为横线、相机取点不可用，属于预期行为。
4. 在「物件」添加一个虚拟料盒，保存并重新载入。核对中心、尺寸和旋转角度。窄屏可切换「物件」与「视图」。切回任务页应仍能正常操作。
5. 检查原版语言选择未被改写。首次试用无需导入生产配置，也不需要连接串口或执行回零。

## 3. 功能入口与修改位置

| 任务 | 源码入口 | 维护注意事项 |
| --- | --- | --- |
| 启动与语言 | [Studio.cmd](../../tools/Studio.cmd) · [Main](../../src/main/java/org/openpnp/Main.java) · [Configuration](../../src/main/java/org/openpnp/model/Configuration.java) | `openpnp.studio` 控制主题与默认工作台，`openpnp.studio.zh` 使用独立语言偏好并默认简体中文，`openpnp.startupTiming` 开启计时。三者可分别排查 |
| 查找与详情 | [IssuesAndSolutionsPanel](../../src/main/java/org/openpnp/gui/IssuesAndSolutionsPanel.java) · [IssuePanel](../../src/main/java/org/openpnp/gui/components/IssuePanel.java) | 配置完成后延迟约 5 秒调度首次查找。分清检测逻辑、列表渲染、选中项的详情和按钮动作 |
| 生成与翻译 | [检测器目录](../../src/main/java/org/openpnp/machine/reference/solutions) · [Solutions](../../src/main/java/org/openpnp/model/Solutions.java) · [IssueText](../../src/main/java/org/openpnp/model/IssueText.java) · [中文资源](../../src/main/resources/org/openpnp/translations_zh_CN.properties) | 问题和方案传 `IssueText.of`，纯展示文字可用 `IssueText.ui`。英文原文与动态参数参与旧状态识别。校对占位符、百分号、HTML 和嵌套短语 |
| 主界面 | [MainFrame](../../src/main/java/org/openpnp/gui/MainFrame.java) · [StudioStyle](../../src/main/java/org/openpnp/gui/twin/StudioStyle.java) · [StudioTabs](../../src/main/java/org/openpnp/gui/twin/StudioTabs.java) | 保留动作、菜单、快捷键及问题指示。`-Dopenpnp.reduceMotion=true` 可关闭新胶囊按钮的悬停渐变 |
| 状态来源 | [GcodeDriver](../../src/main/java/org/openpnp/machine/reference/driver/GcodeDriver.java) · [TwinPoseSource](../../src/main/java/org/openpnp/gui/twin/TwinPoseSource.java) · [TwinPoseFeed](../../src/main/java/org/openpnp/gui/twin/TwinPoseFeed.java) | 被动观察原驱动收发、回零和连接状态。不得用目标位置补齐缺失数据。完整条件见[位置反馈说明](../../TWIN-TELEMETRY.md) |
| 相机与物件 | [StudioBridge](../../src/main/java/org/openpnp/gui/twin/StudioBridge.java) · [StudioPanel](../../src/main/java/org/openpnp/gui/twin/StudioPanel.java) · [TrayLayout](../../src/main/java/org/openpnp/gui/twin/TrayLayout.java) | 界面显示时每 100 毫秒读取一次本地快照。相机取点检查设备空闲、数据有效、前后位置一致和相机偏移。两个点求长度与角度，无法单独求宽和高 |
| 三维绘制 | [MachineScene](../../src/main/java/org/openpnp/gui/twin/MachineScene.java) · [MachineSceneModel](../../src/main/java/org/openpnp/gui/twin/MachineSceneModel.java) · [MachineSceneRenderer](../../src/main/java/org/openpnp/gui/twin/MachineSceneRenderer.java) | 分别负责视角与交互、结构几何、投影与遮挡。核对 N1、N2 的 Z 联动和 A、B 旋转，不能混用机头、嘴尖与 PCB 坐标 |
| 性能分析 | [StartupTiming](../../src/main/java/org/openpnp/util/StartupTiming.java) · [安装版探针](../../tools/startup-probe/README.md) · [Rust 汇总](../../tools/startup-summary/README.md) | 区分累计时间、相邻阶段耗时、采样次数。探针报告仅含分类和时间。安装版仍会按原配置运行脚本 |

### 位置反馈如何到达界面

```mermaid
flowchart TD
    A[原驱动收发事件] --> C[TwinPoseSource]
    B[整机回零事件] --> C
    C --> D[TwinPoseFeed]
    E[连接和轴配置] --> D
    D --> F{回报有效且新鲜}
    F -->|否| G[隐藏机头和五轴读数]
    F -->|是| H[显示最近确认位置]
    H --> I{空闲且相机位置一致}
    I -->|是| J[允许人工记录物件坐标]
    I -->|否| K[拒绝取点]
```

观察开始前已经发生的回零不予追认。见证完整回零后仍需有效的五轴位置回报。移动指令会撤销旧位置，停止确认本身没有坐标。界面刷新频率不代表控制器回报频率。当前显示时限是 2 秒，原厂配置可能在停止后一直缺少新坐标。不要为让画面持续显示而放宽判断。

## 4. 配置、故障排查与回退

| 现象 | 优先检查 |
| --- | --- |
| 启动后仍是旧界面或语言 | 确认启动的是脚本、Java 版本为 17、JAR 名称与脚本一致。Studio 会保留上次语言选择，切换后重启 |
| 中文界面有英文任务 | 抄录阶段、对象和原文，判断是设备名、动态短语、未覆盖检测器还是资源回退。先补复现测试，再改显示文本 |
| 机头隐藏或相机取点被禁用 | 先看状态文字。核对驱动类型、回零观察时机和回报时间。`StudioBridge.crosshair()` 使用 0.05 mm 的坐标一致性检查，这是软件判据，不能代表实机精度 |
| 保存布局失败 | 检查配置目录写权限、输入范围和磁盘是否支持原子移动。布局文件 `studio-v41-layout.properties` 使用 `LumenPnP-4.1-mm-1` 格式，当前最多 80 个物件，不保存机头位置 |
| 启动慢 | 按[基线](VERIFICATION.md)选择同一计时方法。探针源码目录需先构建 JAR。现场只收集脱敏报告，勿提交机器配置、脚本、用户目录、串口信息或客户板图 |

回退时关闭 Studio，保留试验目录作排查，使用原安装版快捷方式及原先的 `%USERPROFILE%\.openpnp2` 或原自定义配置。若曾手动覆盖文件，从对应版本的备份恢复。部分窗口偏好可能共享，单独核对。不要将试验目录整体覆盖到生产目录。源代码回退优先使用独立检出已知版本，保留未提交工作。

## 5. 下一位维护者从哪里开始

先按[验证记录](VERIFICATION.md)复现现有结果，再从[计划 A1 至 A3](ROADMAP.md)选择一项。首次调试汉化优先。提交说明应写明需求编号、影响范围、验证证据、已知限制及回退办法。换料流程维持现状。尚未获得的现场数据和未执行的测试保持待验证状态。

## 6. 本轮试用入口与排查

Windows x64 试用整包若含 `runtime/bin/java.exe`，启动器优先使用包内 Java 17，否则使用系统 Java。第一次建议用 `Studio.cmd --simulator` 新建临时配置。每次运行都会换目录，不用于保留布局。日常入口 `Studio.cmd` 仍指向原 Studio 试验目录，已有目录需先确认内容。启动器不会将硬件仓库的模板装入该目录。

在三维页打开「设备核对」，检查串口设置、双吸嘴、相机和两块校准片的配置快照。该窗口不开串口。原厂 v4.1.0 模板的次级片为零，现场需单独核准。硬件仓库 main 的配置与 v4.1.0 不同，不能覆盖现有机器。不要把界面给出的参考台面当成校准结果。

`StudioProfile` 读取配置，`StudioBridge` 处理界面和取点，`TwinPoseSource` 管理会话与回报序号。渲染层只缓存不含机头的底图和深度。隐藏时恢复底图，改变视角、校准或物件布局后重绘。分格数据以可选的 `N.grid` 字段写入独立布局文件，旧文件没有该字段时按原规则推算。旧版再次保存会丢弃自定义分格，回退前保留布局副本。

### 首次打开与界面检查

Studio 单独保存任务、单板、拼板和调试页的分栏位置。窄屏下检查调试筛选栏换行和帮助入口。若列表数据过长，悬停查看完整值，原机头类名可在详情对象提示中查看。飞达下拉框保留原枚举值。验证中文显示不需要改变供料方式。检查包以模拟器启动为先，不能把两套参考模板直接作为实机配置。

## f9f9aa56 之后的开发变更

- [离线 CAD 来源和重建](../../tools/cad-v41/README.md)列出许可、文件摘要和八组原点。检查 CadAssembly 与 MachineSceneRenderer。使用 JVM 选项 `-Dopenpnp.studio.simpleModel=true` 可退回原参数模型。
- 启动时 StartupAssets 只预取本地 OpenCV、网格及内置模拟图像。原相机按原调用流程打开。可用 `-Dopenpnp.studio.preload=false` 单独停用预取。
- StudioWelcomePanel 提供简体中文入门。Studio.UI 系列新增 612 项本地化文案，英文回退放在调用点。配置错误与设备名等动态数据仍保留原始信息。不要翻译序列化枚举、脚本、指令与用户标识。
- 检查测试记录时区分 CI 的窗口打开事件和 Java 阶段计时的首帧。两者起点不同。

### 便携包的入口

将 tools 下的 Studio.cmd、Start-Simulator.cmd 和 examples 复制到主 JAR 同目录，并保留 lib 及可选的 runtime。Start-Simulator.cmd 调用 Studio.cmd --demo，每次创建新目录，复制一个不含设备参数的布局。Studio.cmd --simulator 仍为空白模拟配置。请勿将 test.jar、测试类或任何 machine.xml 放入便携包。Studio.Dialog 新增 141 项校准指引、视觉与操作确认文案。

## 局域网模块

网络边界在 gui/lan 下的 LanControl、LanIdentity、LanServer 和 LanSessions。gui/twin/LanDesktop 仅在事件线程调用批准的界面操作，预览在后台渲染静态副本。网页资源在 src/main/resources/org/openpnp/gui/lan。便携包保留 Java keytool 和 tools/Studio-Startup.cmd。详见 [LAN.md](LAN.md)。

## 2027-01-02 · 生产准备模块

- [使用和回退](PRODUCTION.md)。入口在 `gui/twin/StudioBridge`。仅 Studio 模式创建 `ProductionHome`，首次点击才构建非模态 `ProductionDesk`，内含 `StockPanel` 与 `PlacementMap`。局域网页面没有库存和文件访问接口。
- `org.openpnp.studio.production` 不依赖运动接口。Sheet 负责表格边界，ProductionPlan 负责核对、备料与两类导出。修改坐标列、分组或编码时必须跑真实 Reference CSV 回读。原导入器只识别 FF FE 字节序标记。
- StockBook 读写当前配置内的 `studio-stock-v1.tsv`，通过锁、原始字节比对和同目录原子移动防止覆盖其他会话。保留损坏文件，退出后从对应库存备份恢复。不要替换 machine.xml 或校准文件。
- Catalog 只在手动操作后查询指定 C 编号。接口失效时保留离线流程，浏览器核对型号和价格。CI 用固定回复测试，避免依赖外部商城。
- 本轮源码基于 `80159027`。Windows 工作流使用该版本与上游作启动对照，结果以对应提交的工作流和随包报告为准。

## 取料辅助 · 从 95d49a95 继续

[完整开发交接](PICK-ENGINEERING.md)包含模块边界、符号、算法、数据契约及复测命令。[现场操作](PICK-FIELD.md)与 [空白模板](../../tools/pick-assist/templates)请一并交给操作员。CameraView 只响应单次新图请求。生产工作流与三维反馈策略保持原有实现。当前禁止把离线输出当作机台控制命令。

## 英制 0402 · 从 53b8e3a2 继续

先读 [PICK-0402](PICK-0402.md)。MicroEdges 仅精修 0402，TrialReview.FirstPass 统计首贴，MicroBench 生成独立几何测试集。保留旧版三阶段输入格式，0402 试放须额外明确首次结果和连续编号。禁止用合成数据放行生产。
