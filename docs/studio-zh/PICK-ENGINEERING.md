# 智能取料 · 开发交接与测试规约

> 英制 0402 有独立的尺寸、采样和首贴判据。请优先阅读[0402 专项手册](PICK-0402.md)。

平台为 OpenPnP 2.6，开发分支 studio/lumenpnp-v41-zh，基线 95d49a95。配套阅读 [现场手册](PICK-FIELD.md) 和 [位置反馈约束](../../TWIN-TELEMETRY.md)。Windows 便携包内的 SOURCES.txt 指向本轮准确提交。以下阈值属于试点筛选，不是设备厂商给出的保证精度。

## 05　程序结构与信任边界

### 从哪里继续开发

Java 源码根为 src/main/java/org/openpnp。分析包 studio/pick 可脱离 OpenPnP 主程序运行，Java 11 兼容。窗口类在 gui/twin，只有 Studio 首页创建入口。

| 位置 | 职责和必须保留的约束 |
| --- | --- |
| ProductionHome、PickDesk、PickSetup | 延迟创建非模态窗口。后台分析，编辑后撤销旧结果。读取新图清除上一组测高和试吸行，保留非练习料位设置并撤销核实标记。换项目时先清空 |
| gui/components/CameraView、PassiveFrames | 在已有回调中复制请求之后的图像，不开相机、不开灯、不发指令。每帧限时 2 秒，过滤、空帧、切换相机和错误图均拒绝。三次回调不保证三次独立曝光 |
| PickVision、PickProfile | 输入图片与显式标尺，输出相对图像偏差。无机台绝对坐标、无相机到嘴尖转换 |
| PairTracker、HeightFit | 水平图像对跟踪、双高度插值、校验面残差和误差预算 |
| TrialReview、PickSession | 按识别、测高、试吸、复测、试放顺序检查。任一环节失败保留原因。仅给评审报告 |
| PickFiles、PickBench、PickPractice | 独立目录保存、无界面复测、合成练习。报告由原始输入重算，不以旧报告为依据 |

### 为什么暂不自动下发运动

原厂 v4.1.0 模板和硬件仓库 64cf68d 的上相机 Z 都是虚拟轴，未启用双高度比例和焦点测高。模板采用 ReferenceNozzle 和 VAC1 / VAC2，存在真空读取配置，但无法从文件证明传感器有效或具备接触保护。两支嘴共用反向联动 Z。原厂模板次级标定点未设，硬件副本两点在底相机同侧，须按实物重新核实。

原厂驱动没有持续五轴位置回报。普通 ok 或运动队列排空不能证明实际到位。禁止为向导自行增加串口查询、使用缓存或以目标坐标代替反馈。现有三维页 2 秒规则仅供显示。读取照片可以离线进行，任何运动适配器必须另行取得经确认的停止状态、位置、回零和时序证据。

### 当前能力边界

识别限孤立、对比明显、近似矩形的非极性元件。托盘与平铺散料仅支持中心候选，不做整盘规划。尚无自动验证盖膜、堆叠、极性、阻值、吸嘴选型、真空采样、底视数据订阅、试吸执行和自动持久化。现场责任人对标定、样本独立性及原始记录真实性负责。

## 06　数据目录与参数契约

**复制模板再填写。** 仓库 tools/pick-assist/templates 或便携包 examples/pick/templates。文本为 UTF-8，可带 BOM，十进制小数点用英文句点。CSV 第一行逐字保留，英文逗号分隔，不支持引号、千位分隔、公式和空白行。每个文本文件最大 256 KiB，CSV 最多 1000 个样本。不要用表格软件打开不可信文件。

| 文件 | 约定 |
| --- | --- |
| setup.txt | 每行 key=value，保留全部键，# 注释可用。中文表单写回时只保留键值 |
| top-1.png 等 | 一张仅预览，三张按 1、2、3 连号。三次保持同一目标与相机不动。GUI 也可选 JPEG。每边 64–5000 px，总量 ≤ 600 万像素，单张 ≤ 16 MiB，不透明原图 |
| height.csv、trials.csv | 表头必需。无记录保留表头。各文件内 id 唯一，字母数字、点、横线或下划线，最多 32 字符 |
| report.txt、DEMO.txt | 保存时生成报告，DEMO 标记练习。报告不参与计算。不得将示例改名当作实测 |
| pairs.csv、labels.csv | 独立辅助目录，需另存图像。标注数据和原始测量不要混入生产配置。评估时另放同版 setup.txt |

### setup.txt 字段

- session / part / slot / tip / revision 依次代表批次、料号、料位、嘴尖与标定版本，使用文字、数字、点、下划线或横线。用斜杠顺序拼成 CSV 的 key。示例 RUN01/R0603/S03/N1-A/REV1。模板 UNSET 不允许声明核实。DEMO- 保留给示例。
- mode 为 TAPE8、TRAY、LOOSE。body 为英制 0402、0603 或 0805，contrast 为 DARK 或 LIGHT。mmPerPixelX / mmPerPixelY 的单位是 mm/px，允许 0.003–0.05。初始值仅供找图，必须现场测量。
- verified 为 YES 或 NO，只记录人工核实声明。topZ 为 UNKNOWN、PARALLAX 或实测顶面数值。zUncertainty、mechanical、material、zMargin 均为正的 mm 数，分别代表独立测高不确定度、机械重复误差上界、料批和治具变化上界、可用垂直余量。
- vacLow / vacHigh 是本嘴尖的实测正常真空区间上下限，使用同一仪表、单位、极性和取样时刻，现场日志须写明。maxXY 为最大径向偏差，maxAngle 为最大绝对角度偏差。0.05 mm 和 2° 是初始筛选值，最终按焊盘与工艺能力核定。

## 07　图像定位和独立标注验收

### 计算原理

在原图灰度直方图上求 Otsu 分割阈值，要求两类均值相差至少 35。四邻域连通域经边缘、面积与中心遮挡检查后，在实际比例下计算二阶矩主轴，沿主轴投影得到长宽。0603 名义 1.60 × 0.80 mm，0805 为 2.00 × 1.25 mm。长宽各允许 ±19%，填充率至少 0.82，长宽比至少 1.3。镜面、端子、孔底颜色和曝光会影响分割。

图像坐标以左上边界为零，像素中心为半整数。w、h 是图像宽高，sx、sy 为每像素毫米数。偏差 ΔX=(x−w/2)×sx，ΔY=(h/2−y)×sy。中心 0.75 mm 半径内必须唯一。后两帧相对首帧偏移不超过 0.04 mm，长轴角偏差不超过 2°。首帧用于画框。单帧测量不进入高度评估。

TAPE8 还要求一对近圆定位孔，孔径 1.50±0.17 mm，孔距 4.00±0.18 mm，元件中心到孔列约 3.50±0.45 mm。中心两侧存在近对称同向元件时才估算邻料间距。孔列不能证明送料方向、料距或元件是否确实存在，一律不据此自动进料。

### 如何建立现场验证集

1. 使用独立夹具、显微测量或经复核的人工标注。先锁定标尺与曝光参数，再分开调参集、验收集。不要用同一视频的相邻帧凑数量。每一批保持同一套参数，按不同料号、吸嘴与照明分开报告。
2. 每个验证目录放 setup.txt、labels.csv 和按 id 命名的 PNG。准备至少 80 张正常图和 20 张拒绝图。拒绝图覆盖空穴、邻料、遮挡、盖膜与反光、重叠和错误封装。标注的 BLOCK 表示必须拒绝。危险件只做离线评估。
3. labels.csv 字段为 key,id,expected,xPx,yPx,angleDeg。OK 的后三项填独立中心与长轴角，BLOCK 的后三项留空。以匹配 setup 的标识替换示例。

```text
RUN01/R0603/S03/N1-A/REV1,N01,OK,492,387,6
RUN01/R0603/S03/N1-A/REV1,B01,BLOCK,,,
```

运行 score。正常命中要求中心误差不超过 maxXY 与 0.05 mm 的较小值，角误差不超过 maxAngle。漏检计入分母。P95 对已检出的正常样本用最近秩计算。建议命中至少 95%，中心误差 P95 ≤ 0.05 mm，危险误检为零。任一危险样本检出都要保留图像并查明原因，不能以整体准确率抵消。

## 08　相机平移估高的实施细节

**前提**　相机已校正，仍有足够随高度变化的透视尺度。平移方向与已校正图像的 X 轴平行。记录带符号的真实相对位移，不得读取目标指令作为实测。基准面和待测表面须固定，镜头、对焦、视角和图像处理在本批内完全一致。

### 从图像对得到像素位移

每个 id 放 id-a.png 与 id-b.png，前后尺寸一致。pairs.csv 的 xBeforePx 和 yBeforePx 为第一张图中易辨顶面纹理的整数像素下标，左上采样点为 (0,0)。优先选小而清晰的二维纹理。不要跨轮廓、落在阴影边界或贴在移动载体上。每次匹配 1–60 对。示例仅展示字段，不可用于设备。

```text
key,id,plane,zMm,travelMm,xBeforePx,yBeforePx
RUN01/R0603/S03/N1-A/REV1,A01,A,10,3.9,650,380
RUN01/R0603/S03/N1-A/REV1,T01,TARGET,,3.9,650,380
```

PairTracker 用 21 × 21 灰度图块和零均值归一化相关性，预计横移量为 travelMm / sx，横向搜索约 ±20% 加 3 px，纵向 ±3 px。拒绝低纹理、峰值低于 0.92、纵向偏差超过 2 px、边界峰及近似并列峰。非整数峰局部二次插值。手工检查生成的 xAfterPx 确实落在同一对象上。不能仅凭高相似度判定匹配正确。

### 从位移得到高度

height.csv 字段为 key,id,plane,zMm,travelMm,xBeforePx,xAfterPx。自动匹配结果可直接生成。也可填独立测得的值。横移为正时物点应向左移动。每行尺度 s=travelMm/(xBeforePx−xAfterPx)，位移绝对值至少 1 mm、50 px，方向一致，与 sx 差异不超过 30%。

A、B、CHECK、TARGET 各至少三组。前三组的同组 zMm 一致，TARGET 留空。用各组中位数得到 sA、sB、sT。要求 sA−sB 至少为 sA 的 0.5%，A ＜ CHECK ＜ B，所有 TARGET 样本必须处于标定范围。算法为局部线性近似。

```text
Z = A + (sT − sA) × (B − A) / (sB − sA)
误差预算 = zUncertainty + 最大残差 + mechanical + material
```

最大残差包含两标定面拟合、独立 CHECK 误差及目标组对中位估计的离散度。示教模式不加入视差残差。预算必须严格小于 zMargin。该经验预算无法排除系统误差，必须另测台面各区域和不同材料。若光学变化不足、表面反光或标尺不稳，保持 UNKNOWN，评估独立测高传感器。

## 09　试吸偏差与独立试放

### 输入数据

trials.csv 首行如下。保留所有失败样本，id 在同一文件中唯一。数值使用英文小数点，禁止单位后缀。以下各行仅说明格式，数量不够形成结论。

```text
key,id,phase,vacuum,vision,dxMm,dyMm,angleDeg,nozzleDeg
RUN01/R0603/S03/N1-A/REV1,T01,PICK,75,OK,0.105,0.010,0.4,0
RUN01/R0603/S03/N1-A/REV1,T02,PICK,76,OK,-0.010,0.105,0.4,90
```

- vacuum 填该颗吸取保持期实测值，包括 PLACE。数值在本嘴标定区间内且 vision 为 OK 才继续。vision 表示复核单件存在、无掉料、可测姿态，PLACE 还要求完整落料。失败填 FAIL，备注写 field-log.csv。异常行阻断分析。程序不能从录入值验证传感器工作状态。
- PICK 与 VERIFY 的 dxMm / dyMm 是**原底视纠偏前，元件中心减吸嘴中心**，已通过底相机标定换至机台右手平面，单位 mm。angleDeg 为实测减预期的有符号长轴角残差，需先消除预旋转并归算到 ±90°。nozzleDeg 为从吸取到测量的实际转角变化，逆时针为正。不能拿原始图像行列或未经确认符号的 OpenPnP 补偿值直接填表。
- PLACE 填独立基准下实际落点减目标落点，使用板坐标，nozzleDeg 填 0。保留底视和试放两份原图。脚本会检查记录数和编号，但无法判断两行是否来自同一颗实物。

### 为什么局部建议有方向

将测得偏心向量用 R(−nozzleDeg) 旋回初始取料方向。示例第二颗逆转 90° 后变成 (+0.105,+0.010) mm，与第一颗一致。若元件中心在嘴尖右侧，则朝右靠近该中心是需要验证的取料假设。若误差来源是吸嘴跳动、相机畸变或底视参考偏移，不能靠修改料位解决。角度只报告残差，不生成转轴命令。

单颗径向偏差大于 0.25 mm 或角度绝对值大于 10° 即拒绝。PICK 至少三颗，分别取 XY 和角度中位数。最大平面散布超过 0.04 mm、角散布超过 1.5°、候选长度超过 0.20 mm 或角度超过 5° 时不出可用建议。组内已在公差内则保留原值。

VERIFY 至少三颗，全部在公差内，平面散布不超过 0.04 mm。需要调整时，取径向 P95 / maxXY 与绝对角度 P95 / maxAngle 中的较大值，复测须改善。PLACE 至少 30 颗，每颗在公差内。以上只代表已提交的记录满足试点筛选。复核人另算首次成功率、掉料率及实际节拍。

## 10　开发者复现与接入顺序

### 无需串口或生产配置的重放

Windows 解压后在包含 Pick-Bench.cmd 的目录中使用 PowerShell。路径可改，examples 的目标必须尚不存在。命令只读本地数据，写带随机后缀的新结果，不覆盖源表。命令成功仅表示生成报告，须阅读报告里的通过或拒绝原因。

```powershell
.\Pick-Bench.cmd examples .\lab
$one = (Get-ChildItem .\lab\COMPLETE -Directory)[0].FullName
.\Pick-Bench.cmd inspect "$one"
.\Pick-Bench.cmd score .\examples\pick\scenes
.\Pick-Bench.cmd pairs .\examples\pick\scenes
```

在 scenes 目录找 pick-score-*.txt、pick-pairs-*.csv。把匹配结果作为 height.csv 放进**另一份**完整练习目录副本，inspect 后查看顶面 Z。示例采用理想整数位移，与现场图像质量无关。现场重放改用自有目录。每个班次保留原始数据、版本、标定依据和异常照片。

### 源码复现

在仓库根目录使用 JDK 17 和 Maven。先读 STUDIO-ZH.md、TWIN-TELEMETRY.md 和 docs/studio-zh 下的交接文档。只使用开发分支。窗口测试必须在一次性用户环境和隔离配置下执行。

```powershell
mvn -B "-Dtest=PickAssistTest" test
mvn -B test
mvn -B package "-DskipTests"
javac --release 11 -encoding UTF-8 -cp target/classes -d target/lab tools/pick-assist/FixtureBuilder.java
java -cp "target/lab;target/classes" org.openpnp.studio.pick.FixtureBuilder target/scenes
java -cp target/classes org.openpnp.studio.pick.PickBench score target/scenes
```

打包命令用于前两轮测试通过后的构建。GUI 按 .github/workflows/studio.yml 中 ProductionSmoke 步骤运行，另加 -Dstudio.testCameraCallbacks=true 可在有模拟相机连续帧的环境核对三帧接收。日志查 PICK PASS、PICK CAMERA PASS 及 PRODUCTION PASS，截图为 prep-pick-*.png。

### 下一位工程师的工作顺序

1. 先用该设备的独立数据集复现。保存底视原图、真空曲线、料号和标定版本。比对固定料带两嘴、不同转角的系统误差。只读接入已存在的测量结果，禁止为采集调用会触发动作的 feed、pick、findOffsets 或 isPartOff。
2. 单独设计带时间戳的采样接口，绑定设备、回零会话、吸嘴、序号和采样时刻。模拟失联、相机冻结、回零中断、双嘴干涉、换料、延迟和重复回报。任何无效状态都应撤销未执行计划，禁止恢复后自动续跑。
3. 运动接入需独立评审和授权。只用原机任务队列与原有安全路径，先做无动作记录，再现场单步验证。执行前后检查两嘴、Z、安全区域和停机条件。把原值、建议值及独立复测结果分开，禁止自动写入全机参数。
4. 后续再评估散料分离、整盘网格、极性识别、自动吸嘴推荐和真实飞达集成。当前没有更改通信协议、供料方式或生产配置。回退时关闭向导并回到已备份的旧版配置即可。
