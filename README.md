# 轻量级恶魔轮盘（DevilRouletteWear）

一款面向 **内存 < 500 MB 设备** 与 WearOS 的极简版《恶魔轮盘》（Buckshot Roulette）。单一 APK 同时覆盖手表与手机，玩法照搬核心规则，全程 Canvas 矢量绘制，启动图标为恶魔头像。

当前版本：**v0.1.2**（versionCode 3）

## 约束达成方式

| 要求 | 实现 |
| --- | --- |
| 内存 < 500 MB | 无第三方库、无 Compose、无内置位图；Paint / RectF / Path 全部预分配；单 Activity + 单自定义 View；Release 开启 R8 + 资源压缩，APK 233 KB |
| 适配 WearOS | 同一 APK；声明 `android.hardware.type.watch` 为非必需；短边刘海绘制模式；震动 + 音效反馈 |
| 手表小屏 | v0.1.2 把圆表安全边距从 30dp 收到 8dp，内容区边长系数从 1.32 提到 1.414，手表界面比 v0.1.1 大约 50%；文字缩放 112%，触控热区按屏幕格宽自适应扩展 |
| DPI / 屏幕形态 | 归一化自适应布局：近方形屏（圆表）取圆内安全正方形，长方形屏（手机）全宽铺开；另保留 `values-round` 等四套限定资源微调边距与字号 |
| 玩法照搬《恶魔轮盘》 | 实弹/空弹、打自己可续回合、啤酒/香烟/手锯/逆变器/放大镜、荷官 AI、逐局加难、4 格血量 |
| 极低画质 | 矢量路径绘制的恶魔脸、道具图标、赌场桌面背景；纯色块 + 线条，无图片文件 |

## 目录结构

```
DevilRouletteWear/
├── app-release-v0.1.2-signed.apk      # 当前已签名可直接安装
├── app-release-v0.1.1-signed.apk      # 上一版
├── app/src/main/java/com/devilroulette/wear/
│   ├── MainActivity.kt                # 唯一 Activity
│   ├── game/GameEngine.kt             # 纯 Kotlin 规则引擎
│   └── ui/
│       ├── GameView.kt                # 页面状态机 + Canvas 渲染 + 触控 + 动画
│       └── SoundManager.kt            # SoundPool 音效管理（12 个短 WAV）
├── app/src/main/res/
│   ├── drawable/ic_launcher_foreground.xml  # 恶魔头像图标
│   ├── raw/                           # 12 个短 WAV（约 181 KB）
│   ├── values/                        # 默认
│   ├── values-round/                  # 圆形手表
│   ├── values-notround/               # 方形屏显式回退
│   ├── values-sw240dp/                # 大屏方形
│   └── values-sw240dp-round/          # 大屏圆形
└── ../versions/                       # 工作目录下的历史版本归档
```

## 直接安装（无需自己构建）

工程根目录下已有签名 APK：**`app-release-v0.1.2-signed.apk`**（233 KB，versionCode 3，自签名，签名已校验）。传到手表或手机上直接点击安装即可。

```bash
adb install -r app-release-v0.1.2-signed.apk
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
- 空弹打自己可以保留回合；实弹命中扣血并红屏闪烁；血量归零的一方会倒地。
- 手锯让下一发实弹造成 2 点伤害；弹仓打空后进入下一局，实弹数逐局增加。
- 右上角「菜单」可返回主界面，也可按返回键。
- **关于页**新增「设为桌面背景」，生成恶魔主题壁纸并调用系统 WallpaperManager 设置；不支持的设备会给出提示。

## 版本历史

历史版本归档位于工作目录 `D:/work/versions/`，当前版本为 **v0.1.2**。每次改动前先复制一份到 `versions/vX.Y.Z/`，并在 `CHANGELOG.md` 追加记录。

开发者：**巴西烤龟 & WorkBuddy**
