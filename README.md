# 恶魔轮盘 · 腕上版（DevilRouletteWear）

一款面向 **内存 < 500 MB 设备** 与 **WearOS 圆形手表** 的极简版《恶魔轮盘》（Buckshot Roulette）。单一 APK 同时覆盖手机与手表，玩法照搬核心规则，画质压到最低——全程 Canvas 矢量绘制，零图片资源。

## 约束达成方式

| 要求 | 实现 |
| --- | --- |
| 内存 < 500 MB | 无第三方库、无 Compose、无图片资源；Paint / RectF 全部预分配；单 Activity + 单自定义 View；Release 开启 R8 + 资源压缩，目标 APK < 1 MB，运行堆 < 25 MB |
| 适配 WearOS | 同一 APK；声明 `android.hardware.type.watch` 为非必需；圆表边缘绘制 + 短边刘海模式；震动反馈 |
| DPI / 圆形表盘 | 200 单位虚拟坐标系按可用安全半径整体缩放；`values-round`、`values-sw240dp-round`、`values-notround`、`values-sw240dp` 四套限定资源 |
| 玩法照搬《恶魔轮盘》 | 实弹/空弹、打自己可续回合、啤酒/香烟/手锯/逆变器/放大镜、荷官 AI、逐局加难、4 格血量 |
| 极低画质 | 纯色块 + 圆形 + 文字，无阴影/渐变/位图/动画资源 |

## 目录结构

```
DevilRouletteWear/
├── app/src/main/java/com/devilroulette/wear/
│   ├── MainActivity.kt              # 唯一 Activity
│   ├── game/GameEngine.kt           # 纯 Kotlin 规则引擎
│   └── ui/GameView.kt               # Canvas 渲染 + 触控
├── app/src/main/res/
│   ├── values/                      # 默认 / 方形屏
│   ├── values-round/                # 圆形手表
│   ├── values-notround/             # 方形屏显式回退
│   ├── values-sw240dp/              # 大屏方形
│   └── values-sw240dp-round/        # 大屏圆形
└── ../versions/                     # 工作目录下的历史版本归档
```

## 构建

本目录没有附带 Gradle Wrapper 的 `.jar`（二进制）。用 Android Studio 打开工程目录即可自动补齐并构建；命令行用户可先执行一次 `gradle wrapper` 生成 wrapper。

- Android Gradle Plugin 8.5.2 / Gradle 8.7 / Kotlin 1.9.24
- compileSdk 34，minSdk 23，targetSdk 34

## 操作

- **开局页 / 结果页 / 终局页**：点击中间按钮或屏幕任意位置继续。
- **瞄准阶段**：先点底部道具栏使用道具（可重复使用多个），再点「打自己」或「打荷官」。
- 空弹打自己可以保留回合；实弹命中扣血；手锯让下一发实弹造成 2 点伤害。
- 弹仓打空后自动进入下一局，实弹数逐局增加。
- 终局点击「再来一局」，或按返回键重开。

## 版本历史

历史版本归档位于工作目录 `D:/work/versions/`，当前版本为 **v0.1.0**。每次改动前请先复制一份到 `versions/vX.Y.Z/`，并在 `CHANGELOG.md` 追加记录。
