# Windows 已安装版 OpenPnP 启动测量

测量已安装的程序，不用编译或替换程序文件。先完整解压到有写入权限的本地目录。保留启动脚本和 `startup-probe.jar` 在同一目录。

## Windows 使用方法

1. 让机器保持空闲，正常退出所有 OpenPnP 窗口。测量会正常打开软件，原有启动脚本和原有设备连接行为也会照常执行。
2. 把安装目录中的 **OpenPnP.exe** 拖到 **Measure-OpenPnP.bat** 上。请使用程序本体，跳过快捷方式和安装包。若装在默认位置，也可直接双击 BAT。
3. 等主窗口打开。记事本会自动显示一份新的 `startup-数字-数字.txt`。报告就在解压目录中。只需保留这些小文件，无需提供电脑上的配置文件或完整日志。
4. 退出 OpenPnP，再独立测两次。保留首次测量并标明有无欢迎弹窗、更新提示或配置重试。把后两次作为对照，不要同时启动多个实例。后续按平常方式打开程序时不会加载探针。

探针只在这一次启动中运行。批处理用 install4j 的 `-J-javaagent` 传递 JVM 参数，无需修改 `.vmoptions`、注册表、系统环境变量或机器配置。探针不改写应用类，不访问硬件，不联网。它从启动线程及 Swing 事件线程的调用栈匹配固定分类，不在报告里保存堆栈、目录、文件正文、设备名或脚本内容。

## 报告怎么看

| 指标 | 含义 |
| --- | --- |
| 启动器至 Java 探针估算 | 启动脚本创建计时标记后，直到 JVM 开始执行探针的近似时间。包含启动器、JVM 启动和探针载入，依赖本地文件时间。 |
| 主窗口打开事件 | 从探针开始计时到 OpenPnP 主窗体的 WINDOW_OPENED 事件分发。可能包含启动脚本和等用户关闭弹窗的时间。 |
| 启动器至主窗口打开估算 | 前两段相加。用它对比同一台电脑几次启动。若文件时间不可靠，报告可能省略这个指标。 |
| 首次主窗口绘制事件分发 | 观测到的第一个主窗体绘制或更新事件。部分系统只产生 Swing 内部重绘，这项可能缺失。该时间点不能证明整个界面已经绘完。 |
| 累计毫秒 | 从探针开始计时到第一次观察到该阶段。只记录分类发生变化的时刻。 |
| 采样次数 | 按阶段统计观测次数，包含可能的等待。目标采样间隔为 15 毫秒，调度可能使间隔更长。次数多的项目值得优先核查，不能用次数乘 15 得到精确耗时。 |

`status=OPENED` 代表捕获到主窗口打开事件。`TIMEOUT` 代表探针 90 秒内未捕获事件，程序仍可继续运行。`INCOMPLETE` 或缺少结束标记说明采样中断。三个状态都不评价设备是否可用。

如果没有报告，先确认旧进程已退出、解压目录可写。含空格的路径已加引号，脚本还会优先使用 Windows 兼容短路径。若旧版 JVM 对中文目录报错，可把解压目录移到纯英文路径后重试。部分第三方启动器不接受 `-J` 参数，精简 Java 运行环境也可能不含 `java.instrument`。直接从原快捷方式启动即可恢复平常的启动方式。

## 其他系统和源码

Linux 或 macOS 的 install4j 启动器可运行 `sh measure-openpnp.sh "/完整路径/OpenPnP"`。macOS 请选择应用包中真正的启动器。脚本会打印本次报告路径。若已有手动 Java 启动命令，可把 `"-javaagent:/完整路径/startup-probe.jar"` 加在 `-jar` 或主类名之前，这时没有外层启动器估算时间。

探针的源码在 `StartupProbe.java`，使用标准 Java API，无第三方运行依赖。完整 JDK 11 或更新版本可在本目录重新生成探针。

```sh
javac --release 11 -encoding UTF-8 -d build StartupProbe.java
jar --create --file startup-probe.jar --manifest MANIFEST.MF -C build .
```

Windows 工作流会用同一探针测试两个打包版本。Windows 批处理、实际安装版启动器和真实机器尚未实测。探针有少量测量开销，请比较相同条件下的报告。

[OpenPnP 2.6 启动器配置](https://github.com/openpnp/openpnp/blob/2.6/OpenPnP.install4j) · [install4j 虚拟机参数说明](https://www.ej-technologies.com/resources/install4j/help/doc/concepts/vmParameters.html)
