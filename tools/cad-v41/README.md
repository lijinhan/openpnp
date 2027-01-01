# 由原厂 v4.1 总装生成离线显示模型

硬件设计版权归 Opulo。原始 CAD 及其派生网格按 CERN-OHL-W-2.0 提供。仓库的 `src/main/resources/org/openpnp/gui/twin/` 随附 NOTICE.txt 和 CERN-OHL-W-2.0.txt。代码沿用项目 GPL-3.0-or-later。名称仅为识别适配设备。此项目由社区维护。

## 可修改源与重建

[原厂 v4.1.0 总装文件](https://github.com/opulo-inc/lumenpnp/blob/93f8124f24e04245a856cc3c9731e8de32d38726/pnp/cad/assembly.FCStd) 可用 FreeCAD 打开。输入的 SHA-256 为 `e127cb30e21f738c714cc876cf199b74fe631f08f17c8fde7b18739fc40124fa`。下载原文件，使用独立 Python 环境执行以下命令。依赖仅用于转换，桌面软件不需要安装 Python 或 FreeCAD。

```sh
python -m pip install -r requirements.txt
OPENBLAS_NUM_THREADS=1 python export.py assembly.FCStd v41.mesh.gz
sha256sum v41.mesh.gz
```

2027-01-01 本分支对原设计的显示转换包括读取可见 BREP、选择组装件、三角化、按零件简化、分组、着色和坐标量化。资源 SHA-256 为 `29296c4677e0b1b60f331ed29048703e74f15ded356e15966bb142a9847511f4`。不同数学库或压缩库版本可能影响字节。仅接受上述原文件，变更输入时须复核对象编号和轴向，并用 CadAssemblyTest 及不同角度的截图复验。

## 坐标与边界

共 424 个零件、316618 个三角形。机架、底部相机、主次校准组件、龙门、机头和左右两组 Z 滑台分别变换。固定参考为 CAD 底部镜头中心 XY (300.357, 134.993) 和 Z 基面 47.27 mm，上相机参考 XY (443.775, 215.172)。各组原点见 export.py 的 ORIGINS。顶点量化间隔 0.025 mm，不能推导装配或测量精度。

省略活动拖链、散件、控制箱内部等细节。吸嘴尖、旋转标记、基准标记和用户布局采用示意几何。装配原点不代表实时位置。机头与龙门仅随可信位姿绘制。缺失次级基准时隐藏该组件。该模型不得用于判断安全间距、校准或生成运动指令。
