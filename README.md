# DSH Dot for Android

[![GitHub stars](https://img.shields.io/github/stars/oxmumu3/dot-android-mobile?style=flat-square&color=eab308)](https://github.com/oxmumu3/dot-android-mobile/stargazers)
[![License: AGPL v3](https://img.shields.io/badge/License-AGPL_v3-blue.svg?style=flat-square)](LICENSE)
[![Platform: Android 9+](https://img.shields.io/badge/Android-9.0%2B%20(API%2028%2B)-3DDC84.svg)](app/build.gradle.kts)
[![Zero-GMS](https://img.shields.io/badge/GMS-Zero%20Dependency-191917.svg)](SECURITY.md)
[![CI](https://github.com/oxmumu3/dot-android-mobile/actions/workflows/ci.yml/badge.svg)](https://github.com/oxmumu3/dot-android-mobile/actions/workflows/ci.yml)

**DSH Dot 原生安卓客户端（Kotlin + Jetpack Compose · Zero-GMS · AGPL-3.0 开源）。**

把你电脑里的 **DeepSeek Harness / MCP Agent** 与手机系统能力安全连在一起：支持 **多台电脑工作台一键切换 + 后台同时在线守候 + 主力断线自动切备用机（如 7×24 Mac Mini）**、**Super Productivity 本机 REST API + SuperSync MCP 双向接入**、同 Wi-Fi / 5G 远程配对电脑工作台（读写系统日历、搜通讯录、设闹钟/倒计时、拉高德/百度地图导航、多步组合卡、App 内 Sentinel 准奏审批、富媒体收件箱），也支持 **电脑离线时自动切入随身轻参谋模式**（挂载本机目录、端侧混合检索、零暴露个人服务凭据库、纸质扫描转宣纸 PDF）。

> **English Summary**: Official open-source (`AGPL-3.0`), Zero-GMS native Android client for **DSH Dot** and **[`dot-iphone-mcp`](https://github.com/oxmumu3/dot-iphone-mcp)**. Built with Kotlin & Jetpack Compose, zero central relay servers, zero telemetry, and full source transparency for every Android permission.


<p align="center">
  <img src=".github/images/feature-graphic.png" alt="DSH Dot Android" width="100%">
</p>

<table>
  <tr>
    <td align="center" width="33%"><img src=".github/images/chat-drawer.png" alt="主参谋对话与准奏卡" width="100%"><br><sub>主参谋对话与准奏卡</sub></td>
    <td align="center" width="33%"><img src=".github/images/memory-portrait.png" alt="4KB 随身记忆盒" width="100%"><br><sub>4KB 随身记忆盒与例行</sub></td>
    <td align="center" width="33%"><img src=".github/images/connect-dark.png" alt="深夜书房与权限连接" width="100%"><br><sub>深夜书房与系统连接</sub></td>
  </tr>
</table>

---

## 一、直接下载安装（APK 验签校验）

- **最新正式版 APK 直链**：[DSH-Dot-android.apk](https://github.com/oxmumu3/dot-android-mobile/releases/latest/download/DSH-Dot-android.apk)（同步镜像于 [`dsh-project-companion/releases/latest`](https://github.com/oxmumu3/dsh-project-companion/releases/latest)）
- **系统要求**：Android 9.0+（API 28+），**100% Zero-GMS**（无 Google Play 服务与 Firebase 依赖，华为 / 小米 / OPPO / vivo / 荣耀等国产 ROM 开箱即用）。
- **官方签名指纹校验**（确认你下载的 APK 来自官方且未被篡改）：
  ```bash
  apksigner verify --print-certs DSH-Dot-android.apk
  # 核对 Signer #1 certificate SHA-256 digest:
  # ae67d8797124c01c437822a2c7918701ce1019f98c80ed337bd25bbcc40e448f
  ```

---

## 二、电脑端配对方式（二选一）

### 方式 A：搭配 DeepSeek Harness 桌面端 `DSH Dot` 插件（全功能协同）

```text
1. 在 DeepSeek Harness 新建会话，点顶部「标准模式」下拉，切到「创造模式」。
2. 复制下面这句话发给 Agent，弹出授权时点「允许」：
请通过插件管理器，从 npm 官方源安装并启用 @oxmumu3/dsh-project-companion@latest。完成后请核对版本和启用状态，再带我打开左侧「DSH Dot」。
（也可以在「插件 -> 添加插件」直接填入 @oxmumu3/dsh-project-companion@latest 安装并启用。）
开源仓库与图文说明（觉得有帮助欢迎点个 Star）：
https://github.com/oxmumu3/dsh-project-companion
```

### 方式 B：搭配任意 MCP 宿主（Claude Code / Codex / Cursor / Antigravity 等）

电脑端配置开源零依赖 MCP 服务 **[`oxmumu3/dot-iphone-mcp`](https://github.com/oxmumu3/dot-iphone-mcp)**（MIT 开源），手机端同样装本 APK 即可配对，让你的 AI Agent 安全调用安卓手机日历、通讯录、闹钟、地图导航、多步组合卡与审批确认。

---

## 三、连不上电脑？30 秒排查指南

如果你在配对页输入 6 位码后提示「未找到待配对的电脑」：

1. **最快方式 —— 扫码秒绑**：点配对页底部 **「改用扫码秒绑」**，直接扫电脑端显示的二维码（不依赖局域网 mDNS 广播或公网信标）。
2. **手动填入局域网地址**：点开 **「指定局域网或远程电脑地址」**，填入电脑端显示的局域网地址（例如 `http://192.168.1.8:58471`），再输入 6 位配对码连接。
3. **升级至 `v1.5.2+`**：`v1.5.2` 已在 [`DotNsdDiscovery.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DotNsdDiscovery.kt) 补齐 `WifiManager.MulticastLock`，解决小米 / 华为 / OPPO / vivo 等国产安卓 ROM 默认丢弃局域网 mDNS 组播包导致自动发现失败的问题。
4. **路由器 / 防火墙排查**：确认电脑与手机在同一 Wi-Fi 且未开启路由器「AP 隔离」，同时电脑防火墙已放行 `58471` 端口（或电脑端使用 HTTPS / Tailscale 远程地址）。

---

## 四、权限与隐私全透明审计表

本 App **无中心云端服务器、无第三方统计/广告 SDK、无云备份（`allowBackup="false"`）**。每一条权限均可直接点进源码逐行审计（详见 [SECURITY.md](SECURITY.md)）：

| 权限 | 用途 | 对应源码 |
| :--- | :--- | :--- |
| `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | 直连你自己的电脑守护桥（局域网 / 个人 HTTPS / Tailscale），或连接你自填的独立模型与个人服务 HTTPS 接口 | [`DotApiClient.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotApiClient.kt) · [`DotStandaloneEngine.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotStandaloneEngine.kt) · [`DotSecretVault.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotSecretVault.kt) |
| `CHANGE_WIFI_MULTICAST_STATE` | 局域网配对期间申请 `MulticastLock`，让 Android NSD (`_dotmobile._tcp.`) 发现同一 Wi-Fi 下的电脑 | [`DotNsdDiscovery.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DotNsdDiscovery.kt) |
| `READ_CALENDAR` / `WRITE_CALENDAR` | 同步「今天」日程视图；写入新日程**必须经过模型外 Sentinel 确认卡人工准奏** | [`AndroidCalendarSyncManager.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/AndroidCalendarSyncManager.kt) · [`DeviceConnectorHub.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DeviceConnectorHub.kt) |
| `READ_CONTACTS` | 按需检索单个联系人电话/邮箱（仅只读、不批量上传） | [`DeviceConnectorHub.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DeviceConnectorHub.kt) |
| `SET_ALARM` | 通过系统 `AlarmClock` Intent 设定闹钟与倒计时 | [`DeviceConnectorHub.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DeviceConnectorHub.kt) |
| `CAMERA`（可选） | 扫配对二维码、主动拍照提问或纸质文档扫描转 PDF | [`QRScannerSheet.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/ui/QRScannerSheet.kt) · [`DotLocalPdfFactory.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotLocalPdfFactory.kt) |
| `RECORD_AUDIO` | 主动点击语音输入时进行听写 | [`MuseChatDrawerSheet.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/ui/MuseChatDrawerSheet.kt) |
| `POST_NOTIFICATIONS` / `FOREGROUND_SERVICE*` | 可选常驻保活通知，确保审批卡与长回复流式传输不被系统误杀 | [`DotLiveGuardService.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DotLiveGuardService.kt) · [`DotNotificationHelper.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DotNotificationHelper.kt) |

---

## 五、从源码自行编译与审计

环境要求：**JDK 21** + **Android SDK（API 36）**。

```bash
git clone https://github.com/oxmumu3/dot-android-mobile.git
cd dot-android-mobile

# 运行全部单元测试 + Android Lint + 构建 Debug APK
./gradlew testDebugUnitTest lintDebug assembleDebug

# Debug APK 输出路径：
# app/build/outputs/apk/debug/app-debug.apk
```

---

---

## 更新日志、问题反馈与支持

- **更新日志与安装包**：查看 [GitHub Releases](https://github.com/oxmumu3/dot-android-mobile/releases)
- **问题排查与功能建议**：欢迎附环境版本与最小复现到 [GitHub Issues](https://github.com/oxmumu3/dot-android-mobile/issues) 留言
- **收藏关注**：如果这个项目帮到了你，欢迎点右上角 **Star** 收藏，方便后续追踪更新

## oxmumu3 · DSH 生态开源矩阵

| 项目 | 定位 | 核心能力 |
| :--- | :--- | :--- |
| **DSH Dot（桌面 + 手机桥）** | [`oxmumu3/dsh-project-companion`](https://github.com/oxmumu3/dsh-project-companion) | 私人参谋与项目助手：今天首屏、原生会话推进、微信/iOS/Android 全端同步 |
| **发现好插件** | [`oxmumu3/dsh-plugin-finder`](https://github.com/oxmumu3/dsh-plugin-finder) | 按任务目标拼装 14,000+ 社区插件，缺口自动带避坑经验进创造模式补齐 |
| **Dot 记忆总线** | [`oxmumu3/dot-memory`](https://github.com/oxmumu3/dot-memory) | 跨 6 端本机 Agent（Claude/Codex/Antigravity/DSH 等）共享 4KB 活体记忆与实体 Wiki |
| **乐乐家庭助手** | [`oxmumu3/dsh-family-assistant`](https://github.com/oxmumu3/dsh-family-assistant) | 让爸妈在微信里各自拥有专属助手，统一工作台看顾提醒与每日简报 |
| **AI 分身工作台** | [`oxmumu3/ai-twin-starter`](https://github.com/oxmumu3/ai-twin-starter) | 把本机项目与经验提炼成可控数字分身，支持网页扫码体验与敏感越权拦截 |
| **顺带私教** | [`oxmumu3/dsh-incidental-learn`](https://github.com/oxmumu3/dsh-incidental-learn) | 平时干活不打断，只在关键决策点顺手沉淀可复盘的经验手账 |
| **iPhone 系统能力 MCP** | [`oxmumu3/dot-iphone-mcp`](https://github.com/oxmumu3/dot-iphone-mcp) | 零中心服务器让电脑 AI Agent 直连 iPhone 日历/提醒/健康/捷径与灵动岛审批 |
| **DSH 插件避坑经验库** | [`oxmumu3/dsh-plugin-lessons`](https://github.com/oxmumu3/dsh-plugin-lessons) | 公开可核对的 DeepSeek Harness 插件踩坑记录与最佳实践速查库 |
| **DSH 生态精选与客观雷达** | [`oxmumu3/dsh-ecosystem-feed`](https://github.com/oxmumu3/dsh-ecosystem-feed) | 每日自动刷新的 DeepSeek Harness 生态快照与社区精选公共信源 |

---
## 六、开源协议、品牌边界与贡献

- **代码许可**：本仓库全部源码采用 **[GNU Affero General Public License v3.0 (`AGPL-3.0`)](LICENSE)** 开源。欢迎审计、学习、自编译和遵循 AGPL-3.0 条款的二次开发；任何公开分发或作为网络服务提供的修改版本均须遵循 AGPL-3.0 开源其完整衍生源码。
- **品牌与图标素材（不在 AGPL 授权范围内）**：`DSH Dot` 名称、官方包名 `ai.finvo.dot.mobile`、宣纸印章启动图标与官方视觉资产归 `TECHBOOKS LTD` 保留所有权利，详见 **[ASSETS.md](ASSETS.md)**。若公开发布修改版/衍生版，请更换为你自己的应用名称、包名与图标，并清楚注明源自本仓库。
- **参与贡献（CLA）**：欢迎提 Issue 与 PR！提交 PR 即表示同意 **[CLA.md](CLA.md)**（你保留自身贡献版权，同时授予维护方 `TECHBOOKS LTD` 包含商店分发与双许可在内的使用权），详见 [CONTRIBUTING.md](CONTRIBUTING.md)。
- **商业授权**：如需闭源商业集成或企业 OEM 授权，请在本仓库提交 Issue 联系 `TECHBOOKS LTD`。
- **第三方组件与字体许可**：详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 及 App 内「连接 → 开源组件许可」。

---

## Acknowledgments & Design Inspiration

This Android client is an **independent, clean-room implementation** (`0` lines of source code copied from the inspiration projects below). Architectural and interaction patterns were informed by studying public open-source ecosystems:

- **[Linger](https://github.com/simplexai-labs/linger)** — Inspired silent `.REMOTE -> .LAN` hot-upgrade, cross-device presence suppression, and consecutive background failure diagnostics.
- **[OpenClaw](https://github.com/openclaw/openclaw)** — Inspired structured proactive delivery and asynchronous worker control patterns.
- **[ds-harness-remote](https://github.com/liguobao/ds-harness-remote)** & **[dsh-Go](https://github.com/ccch1mneyyy/dsh-Go)** — Inspired lightweight mobile projection over desktop DeepSeek Harness sessions and transparent AGPL-3.0 + separate `ASSETS.md` open-source governance.

*(Disclaimer: DSH Dot is an independent community project by TECHBOOKS LTD and is not affiliated with or endorsed by DeepSeek.)*
