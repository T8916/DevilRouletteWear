# 轻量级恶魔轮盘（DevilRouletteWear）

面向 **内存 < 500 MB 设备** 与 WearOS 的极简版《恶魔轮盘》。单一 APK 覆盖手机与手表，Canvas 矢量绘制，零第三方依赖。v0.1.3b 新增**局域网双人联机**，v0.1.3c 修复「连接失败：null」，v0.1.3d 修复「NetworkOnMainThreadException 无详细信息」。

当前版本：**v0.1.3d**（versionCode 6）

## 联机怎么用（重要）

不用账号、不用互联网、不用 Google Play 服务：

1. 两台设备连**同一个 Wi-Fi**，或者一台开**手机热点**、另一台连上这个热点。
2. 两台设备都装本 APK，都进「主菜单 → 联机对战」。
3. 一台点「**创建房间**」（房主）；另一台停留几秒，列表里会出现房间，点它加入（访客）。若没出现，点「重新搜索」。
4. 房主点「开始第 1 局」，访客看到同步的界面后即可轮流行动。
5. 房主 = 玩家位，访客 = 荷官位。轮到谁，谁才能点「打自己 / 打对手」和道具。

限制：这是**局域网**联机，不在同一网络就连不上；首次发现依赖 UDP 广播，少数 ROM 禁广播时可能搜不到。断线或连接失败会自动回到联机页并重新搜索。

v0.1.3c 起，房主页会显示**本机 IP**；房间列表显示的是房主房间码、昵称和**可达 IP**。若连接失败，提示会写明超时/拒绝/地址无效等具体原因，不再出现「null」。房主 TCP 端口被占用时会自动换空闲端口。

v0.1.3d 起，socket 创建、端口绑定、TCP 连接、数据流读写全部在后台线程执行，UI 线程只做轻量状态切换；不会再因在主线程调用网络 API 抛 `NetworkOnMainThreadException`。

## 约束达成方式

| 要求 | 实现 |
| --- | --- |
| 内存 < 500 MB | 零第三方库、零 Compose、零内置位图；Paint / Path / RectF 预分配；单 Activity + 单 View；R8 + 资源压缩，APK 259 KB |
| WearOS | 同 APK；手表硬件声明为非必需；短边刘海绘制；震动 + 音效 |
| 手表小屏 | 圆表安全边距 8dp，内容边长系数 1.414，文字 112%，触控热区按格宽自适应扩展 |
| 联机 | 原生 `java.net`：UDP 定向广播发现 + TCP 行分隔协议 + JSON 状态 + 2s 心跳；主机权威，访客只发动作 |
| 玩法 | 实弹/空弹、空弹打自己续手、4 格血、逐局加难、五道具、荷官 AI（单机）/远程玩家（联机） |
| 画质 | 恶魔脸、道具、赌场桌面背景全部矢量路径，无图片文件 |

## 目录结构

```
DevilRouletteWear/
├── app-release-v0.1.3d-signed.apk      # 当前已签名安装包
├── app/src/main/java/com/devilroulette/wear/
│   ├── MainActivity.kt
│   ├── game/GameEngine.kt              # 规则引擎（含双人道具池、远程荷官位）
│   ├── net/
│   │   ├── NetSession.kt               # UDP 发现 / TCP 会话 / 心跳
│   │   └── GameStateCodec.kt           # 状态快照 JSON 编解码
│   └── ui/
│       ├── GameView.kt                 # 六个页面 + 动画 + 触控 + 联机渲染
│       ├── SoundManager.kt             # 12 个 WAV，SoundPool
│       └── SettingsStore.kt            # SharedPreferences：音效/震动/昵称
├── app/src/main/res/raw/               # 12 个短 WAV（约 181 KB）
├── app/src/main/res/values*/           # 默认 / round / notround / sw240dp 组合限定
└── ../versions/                        # 历史版本归档
```

## 直接安装

工程根目录 `app-release-v0.1.3d-signed.apk`（259 KB，versionCode 6，签名已校验）：

```bash
adb install -r app-release-v0.1.3d-signed.apk
```

WearOS 手表可用配套应用的侧载功能，或在手表开启开发者选项后 adb 直连安装。

签名：keystore `app/devilroulette-release.jks`，别名 `devilroulette`，store/key 密码均为 `devilroulette2026`，自签名证书 CN=DevilRouletteWear。

## 从源码构建

本机已完成真实编译：AGP 8.5.2 / Gradle 8.7 / JDK 17 / Android SDK 34，命令 `gradle assembleRelease`。compileSdk 34 / minSdk 23 / targetSdk 34。Gradle Wrapper 的 `.jar` 未随工程提供，命令行用户需先执行 `gradle wrapper`。

## 其他设置

「主菜单 → 设置」可切换**音效**、**震动**，循环选择**联机昵称**，并进入关于页。设置用 SharedPreferences 持久化，重启后保留。

## 版本历史

`D:/work/versions/` 保存各版本源码快照与 APK，当前 v0.1.3d；变更见 `CHANGELOG.md`。开发者：**巴西烤龟 & WorkBuddy**。
