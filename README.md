# 恶魔轮盘 · 腕上版（DevilRouletteWear）

一款面向 **内存 < 500 MB 设备** 与 WearOS 的极简版《恶魔轮盘》（Buckshot Roulette）。单一 APK 同时覆盖手表与手机，玩法照搬核心规则，全程 Canvas 矢量绘制，无位图资源。

当前版本：**v0.1.1**

## 约束达成方式

| 要求 | 实现 |
| --- | --- |
| 内存 < 500 MB | 无第三方库、无 Compose、无位图；Paint / RectF / Path 全部预分配；单 Activity + 单自定义 View；Release 开启 R8 + 资源压缩，APK 142 KB |
| 适配 WearOS | 同一 APK；声明 `android.hardware.type.watch` 为非必需；短边刘海绘制模式；震动 + 音效反馈 |
| DPI / 屏幕形态 | v0.1.1 起改为归一化自适应布局：近方形屏（圆表）取圆内安全正方形，长方形屏（手机）全宽铺开；另保留 `values-round` 等四套限定资源微调边距与字号 |
| 玩法照搬《恶魔轮盘》 | 实弹/空弹、打自己可续回合、啤酒/香烟/手锯/逆变器/放大镜、荷官 AI、逐局加难、4 格血量 |
| 极低画质 | 矢量路径绘制的恶魔脸与道具图标，纯色块 + 线条，无图片文件 |

## 目录结构

```
DevilRouletteWear/
├── app-release-v0.1.1-signed.apk      # 已签名可直接安装
├── app/src/main/java/com/devilroulette/wear/
│   ├── MainActivity.kt                # 唯一 Activity
│   ├── game/GameEngine.kt             # 纯 Kotlin 规则引擎
│   └── ui/
│       ├── GameView.kt                # 页面状态机 + Canvas 渲染 + 触控
│       └── SoundManager.kt            # SoundPool 音效管理
├── app/src/main/res/
│   ├── raw/                           # 7 个短 WAV 音效（约 96 KB）
│   ├── values/                        # 默认
│   ├── values-round/                  # 圆形手表
│   ├── values-notround/               # 方形屏显式回退
│   ├── values-sw240dp/                # 大屏方形
│   └── values-sw240dp-round/          # 大屏圆形
└── ../versions/                       # 工作目录下的历史版本归档
```

## 直接安装（无需自己构建）

工程根目录下已有签名 APK：**`app-release-v0.1.1-signed.apk`**（142 KB，versionCode 2，自签名，签名已校验）。传到手表或手机上直接点击安装即可。

```bash
adb install -r app-release-v0.1.1-signed.apk
```

WearOS 手表如果通过手机安装，可用 Wear OS 配套应用里的「侧载 APK」，或在手表上开启开发者选项后用 adb 直连安装。

签名信息：

- keystore：`app/devilroulette-release.jks`（已在 `.gitignore` 中排除，不会进版本库）
- 别名：`devilroulette`，store/key 密码均为 `devilroulette2026`
- 证书：CN=DevilRouletteWear，自签名，有效期 10000 天

## 从源码构建

本机已完成真实编译：Android Gradle Plugin 8.5.2 / Gradle 8.7 / JDK 17 / Android SDK 34，命令为 `gradle assembleRelease`。用 Android Studio 打开工程目录同样可以直接构建，签名配置已写入 `app/build.gradle.kts`。

- compileSdk 34，minSdk 23，targetSdk 34
- Gradle Wrapper 的 `.jar` 二进制未随工程提供；命令行用户需先执行一次 `gradle wrapper`。

## 操作

- 启动进入**主菜单**：开始游戏、新手教程、关于。
- **新手教程**：4 页图解，讲目标、开枪规则、道具、胜负。
- **开局页 / 结果页 / 终局页**：点击中间按钮或屏幕任意位置继续。
- **瞄准阶段**：先点道具图标使用道具（可叠加），再点「打自己」或「打荷官」。
- 空弹打自己可以保留回合；实弹命中扣血；手锯让下一发实弹造成 2 点伤害。
- 弹仓打空后进入下一局，实弹数逐局增加。
- 右上角「菜单」可返回主界面，也可按返回键。

## 版本历史

历史版本归档位于工作目录 `D:/work/versions/`，当前版本为 **v0.1.1**。每次改动前先复制一份到 `versions/vX.Y.Z/`，并在 `CHANGELOG.md` 追加记录。
