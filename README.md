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

## 直接安装（无需自己构建）

工程根目录下已有签名 APK：**`app-release-v0.1.0-signed.apk`**（42 KB，自签名，签名已校验）。传到手表或手机上直接点击安装即可。

也可以用 adb：

```bash
adb install -r app-release-v0.1.0-signed.apk
```

WearOS 手表如果通过手机安装，可用 Wear OS 配套应用里的「侧载 APK」，或在手表上开启开发者选项后用 adb 直连安装。

签名信息：

- keystore：`app/devilroulette-release.jks`（已在 `.gitignore` 中排除，不会进版本库）
- 别名：`devilroulette`，store/ key 密码均为 `devilroulette2026`
- 证书：CN=DevilRouletteWear，自签名，有效期 10000 天

## 从源码构建

本机已完成真实编译：Android Gradle Plugin 8.5.2 / Gradle 8.7 / JDK 17 / Android SDK 34，命令为 `gradle assembleRelease`。用 Android Studio 打开工程目录同样可以直接构建，签名配置已写入 `app/build.gradle.kts`。

- compileSdk 34，minSdk 23，targetSdk 34
- Gradle Wrapper 的 `.jar` 二进制未随工程提供；命令行用户需先执行一次 `gradle wrapper`。

## 操作

- **开局页 / 结果页 / 终局页**：点击中间按钮或屏幕任意位置继续。
- **瞄准阶段**：先点底部道具栏使用道具（可重复使用多个），再点「打自己」或「打荷官」。
- 空弹打自己可以保留回合；实弹命中扣血；手锯让下一发实弹造成 2 点伤害。
- 弹仓打空后自动进入下一局，实弹数逐局增加。
- 终局点击「再来一局」，或按返回键重开。

## 版本历史

历史版本归档位于工作目录 `D:/work/versions/`，当前版本为 **v0.1.0**。每次改动前请先复制一份到 `versions/vX.Y.Z/`，并在 `CHANGELOG.md` 追加记录。
