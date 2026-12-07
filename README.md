# 恶魔轻量转盘（DevilRouletteWear）

**简体中文** | [English](README_EN.md)

面向 **内存 < 500 MB 设备** 与 WearOS 的极简版《恶魔轮盘》。单一 APK 覆盖手机与手表，Canvas 矢量绘制，零第三方依赖。支持局域网双人联机、六档单人难度与三套主题背景。

当前版本：**v1.0.0**（versionCode 7）

## 直接安装

工程根目录 `app-release-v1.0.0-signed.apk`（261 KB，versionCode 7，签名已校验）：

```bash
adb install -r app-release-v1.0.0-signed.apk
```

WearOS 手表可用配套应用的侧载功能，或开启开发者选项后 adb 直连安装。

签名：keystore `app/devilroulette-release.jks`，别名 `devilroulette`，store/key 密码均为 `devilroulette2026`，自签名证书 CN=DevilRouletteWear。自签名可侧载，上 Play 商店才需要正式签名。

## 单人难度（6 档）

在「主菜单 → 设置 → 难度」循环切换，选择会持久保存，开始单人游戏时生效。联机双方固定为第 3 档标准血量。

| 档位 | 名称 | 玩家命数 | 荷官命数 | 荷官失误率 | 实弹加成 |
| --- | --- | --- | --- | --- | --- |
| 1 | 新手 | 6 | 3 | 35% | 无 |
| 2 | 轻松 | 5 | 4 | 28% | 无 |
| 3 | 标准 | 4 | 4 | 20% | 无 |
| 4 | 困难 | 4 | 5 | 12% | 无 |
| 5 | 噩梦 | 3 | 6 | 6% | +1 实弹 |
| 6 | 地狱 | **2** | 7 | 0% | +1 实弹 |

血条会按当前档位的实际命数绘制，不再固定 4 格。

## 主题背景（3 套）

「设置 → 背景」循环切换，即时生效并持久保存：

1. **红绒赌桌**：暗红木框、红绒台呢、五芒星、筹码、扑克、血迹与蜡烛（默认）。
2. **血月地狱**：血月、恶魔角剪影、锁链、血迹与余烬。
3. **黄金赌场**：绿呢台面、金色轮盘圈、筹码、扑克与金屑。

全部矢量绘制，无位图资源；关于页仍可一键设置恶魔主题桌面背景。

## 联机怎么用

不用账号、不用互联网、不用 Google Play 服务：

1. 两台设备连**同一个 Wi-Fi**，或者一台开**手机热点**、另一台连上这个热点。
2. 两台设备都装本 APK，都进「主菜单 → 联机对战」。
3. 一台点「**创建房间**」（房主）；另一台停留几秒，列表里会出现房间，点它加入（访客）。若没出现，点「重新搜索」。
4. 房主点「开始第 1 局」，访客看到同步的界面后即可轮流行动。
5. 房主 = 玩家位，访客 = 荷官位。轮到谁，谁才能点「打自己 / 打对手」和道具。

房主页会显示**本机 IP**，房间列表显示房间码、昵称和可达 IP。连接失败会写明超时/拒绝/地址无效等具体原因；失败后自动重新搜索。房主 TCP 43721 端口被占用时自动换空闲端口。

限制：**仅限局域网**；个别 ROM 隔离 UDP 广播时可能搜不到房间（可换热点）；无房间密码与加密，适合面对面玩。本机没有两台真机，双设备实机联调未做。

## 设置项

「主菜单 → 设置」包含：音效开关、震动开关、**随机三位数字昵称**（点一下换一个）、**难度 1–6**、**背景 1–3**、关于入口。设置用 SharedPreferences 持久化，重启保留。

新手教程 4 页图解，上一页/下一页/退出按钮均可正常翻页与返回。任意页面按系统返回键回主菜单。

## 约束达成方式

| 要求 | 实现 |
| --- | --- |
| 内存 < 500 MB | 零第三方库、零 Compose、零内置位图；Paint / Path / RectF 预分配；单 Activity + 单 View；R8 + 资源压缩，APK 261 KB |
| WearOS | 同 APK；手表硬件声明为非必需；短边刘海绘制；震动 + 音效 |
| 手表小屏 | 圆表安全边距 8dp，内容边长系数 1.414，文字 112%，触控热区按格宽自适应扩展 |
| 联机 | 原生 `java.net`：UDP 定向广播发现 + TCP 行分隔协议 + JSON 状态 + 2s 心跳；主机权威，访客只发动作；网络 I/O 全部在后台线程 |
| 玩法 | 实弹/空弹、空弹打自己续手、逐局加难、五道具、荷官 AI（单机）/远程玩家（联机） |
| 画质 | 恶魔脸、道具、三套背景全部矢量路径，无图片文件 |

## 目录结构

```
DevilRouletteWear/
├── app-release-v1.0.0-signed.apk      # 当前已签名安装包
├── app/src/main/java/com/devilroulette/wear/
│   ├── MainActivity.kt
│   ├── game/GameEngine.kt              # 规则引擎（六档难度、双人道具池、远程荷官位）
│   ├── net/
│   │   ├── NetSession.kt               # UDP 发现 / TCP 会话 / 心跳（全后台线程）
│   │   └── GameStateCodec.kt           # 状态快照 JSON 编解码
│   └── ui/
│       ├── GameView.kt                 # 六个页面 + 三套背景 + 动画 + 触控 + 联机渲染
│       ├── SoundManager.kt             # 12 个 WAV，SoundPool
│       └── SettingsStore.kt            # SharedPreferences：音效/震动/昵称/难度/背景
├── app/src/main/res/raw/               # 12 个短 WAV（约 181 KB）
├── app/src/main/res/values*/           # 默认 / round / notround / sw240dp 组合限定
└── CHANGELOG.md                        # 版本变更记录
```

## 从源码构建

本机已完成真实编译：AGP 8.5.2 / Gradle 8.7 / JDK 17 / Android SDK 34，命令 `gradle assembleRelease`。compileSdk 34 / minSdk 23 / targetSdk 34。Gradle Wrapper 的 `.jar` 未随工程提供，命令行用户需先执行 `gradle wrapper`。

## 版本历史

当前 v1.0.0，各版本变更见 [CHANGELOG.md](CHANGELOG.md)。开发者：**巴西烤龟 & WorkBuddy**。
