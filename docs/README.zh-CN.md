# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · 简体中文 · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

**运行要求** ARM64 Android 16（API 36）及以上、root 环境、支持 `Xposed API 102` 的框架（如 Vector）

Legacy Game Tools 是一款兼容性模块，用于修复 D4DJ D4U 与 SEKAI 体验版在现代 Android 上启动即崩溃的问题。支持按游戏单独开关，并为 SEKAI 提供防扣血及缩短等待时间选项。

## 支持的游戏

| 游戏 | 支持版本 | 包名 |
| --- | --- | --- |
| D4DJ D4U（体验版） | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| SEKAI（体验版） | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

启动兼容性修复仅适用于上述体验版中包含的特定 `arm64-v8a` Unity 引擎构建版本，不适用于同名其他应用、正式版或不同引擎构建版本。

在安装游戏之前即可在 Legacy Game Tools 中预先保存配置；在框架中勾选目标游戏后，安装完成首次启动即会生效。

## 主要功能

### 启动兼容性修复（通用）

旧版 Unity 的内存追踪表在现代 Android 内存地址分布较广时会耗尽空位并触发崩溃。本模块仅辅助记录原表容纳不下的地址，实际内存分配与释放仍完全由游戏本体执行。

### SEKAI 体验版选项

以下功能仅在 **1.0.0 / code 200005** 且开启 **启用兼容性修复** 时生效，更改将在下次启动游戏进程时应用：

- **[两位字母数字 BPM ID 读取](sekai-bpm.md)** 会随启动修复自动启用，使游戏能够读取 `0A`、`ZZ` 等 ID，不改动 BPM 数值、音符时机与音频。
- **演出期间防止生命值减少**（默认开启）仅阻止生命值扣减，保留 Miss 判定、分数、连击与回血。完整打完歌曲并到达结算画面尚未在实机上验证。[生命值保护详情](sekai-life.md)

**[缩短标题画面与演出开始等待时间](sekai-flow.md)** 包含两个可独立开关的选项（均默认开启），数据加载、认证及音画同步均保持不变：

- **点击跳过标题语音**：在标题语音等待或播放期间点击屏幕即可继续，无需等待语音播完。
- **缩短演出加载白色过渡**：省去白色淡入前的等待时间，同时保留淡入时长与粒子效果；在单人演出中音频就绪后确认淡入与游戏原生过渡均结束，并在下一帧提前结束 6 秒固定等待（无法确认完成时按原逻辑等待约 6 秒）。

### 界面、外观与许可证

- 每个游戏卡片支持安装前预配置与查看上次启动时的修复状态；已安装的游戏可直接点击 **打开游戏** 启动。
- 在 Material 3 界面中开启 **Material You（动态取色）** 可跟随壁纸配色；关闭或不支持时使用标准蓝色主题。
- 全屏 **开源许可证** 页面展示本应用与各组件的许可证及归属声明，支持按名称、许可证或 ID 搜索与复制文本。

## 支持语言

本应用支持全部 10 种语言，并支持在 Android 13 及以上系统的“应用语言”设置（`android:localeConfig`）中单独切换语言：

- 日本語（`ja`）
- English（`en`）
- 한국어（`ko`）
- 简体中文（`zh-CN`）
- 繁體中文（`zh-TW`）
- Русский（`ru`）
- Português (Brasil)（`pt-BR`）
- Bahasa Indonesia（`id`）
- Türkçe（`tr`）
- Español（`es`）

## 安全性与性能设计

### 崩溃保护（CrashGuard）

关闭兼容性修复期间的崩溃不计入统计。开启状态下若连续 3 次启动失败，下次启动将自动暂停该游戏的兼容 Hook。模块通过 `ApplicationExitInfo` 避免将正常进程退出误判为崩溃，且若距上次启动超过 10 分钟则不计入先前失败。

若应用显示 **因崩溃保护已暂停**，请选择该游戏的 **重置崩溃保护** 并确认；下次启动游戏即重新生效。模块、游戏或系统构建版本更新时也会自动重置。

### 动态 Hook 解析与缓存

仅在 SEKAI 开启 **点击跳过标题语音** 时于后台定位 Unity 焦点处理函数，并按游戏 APK、模块版本与系统构建版本缓存结果，缓存有效期间不再重复扫描。

### 开机后首次解锁

依赖配置或缓存的 Hook 会等待[开机后首次解锁](first-unlock.md)后再初始化。借助 Android 系统解锁通知，无需轮询或常驻服务，后续普通锁屏也不会重复初始化。

### 体积优化与热重载

发布版使用 R8 优化代码以降低游戏进程内的 DEX 内存占用，同时将原生库限定为 `arm64-v8a`、语言资源限定为支持的 10 种语言（`en`、`ja`、`ko`、`zh-rCN`、`zh-rTW`、`ru`、`pt-rBR`、`in`、`tr`、`es`）以减小 APK 体积。

当游戏加载兼容原生库后，模块会拒绝热重载；更新后请完全关闭游戏再重新打开。

## 安装与使用

1. 从 [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) 或 [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) 安装签名发布版 APK。
2. 在 root 环境下打开 Vector 等支持 `Xposed API 102` 的框架，启用 Legacy Game Tools 并仅勾选上述两款体验版（无需勾选 SystemUI 或系统框架）。
3. 在 Legacy Game Tools 中确认目标游戏的 **启用兼容性修复** 已开启，并按需调整 SEKAI 选项。
4. 若游戏正在运行，请完全关闭后重新打开。无需修改游戏 APK、存档或重启设备。

**停用方法**：关闭目标游戏的 **启用兼容性修复**，或在框架中禁用整个模块，随后重启游戏即可恢复原行为，无需删除游戏数据。

## 验证范围与限制

两款体验版的在线服务均已终止。本模块不会恢复服务器连接，也不分发游戏数据，无法保证联网等待之后的流程或完整游戏功能。

在 **Android 17 / Galaxy S26 Ultra** 上的实机验证范围如下：

| 游戏 | 已验证行为 |
| --- | --- |
| D4DJ D4U | 正常启动至联网等待画面（Connecting…） |
| SEKAI | 显示启动提示、播放标题语音时点击进入演出菜单、白色过渡后开始演出。[实机验证记录](sekai-flow-validation.md) |

其他系统版本与设备尚未验证。Legacy Game Tools 是非官方兼容性模块，与各游戏版权方无关。

## 许可证与相关文档

Legacy Game Tools 基于 [MIT License](../LICENSE) 发布，不包含游戏程序、图像/音频资源或 Unity 库。

### 开发者资料

- [启动崩溃原因与兼容性修复实现](development.md)
- [构建环境](build-environment.md)
- [签名与发布流程](releasing.md)
- [CPU/内存效率与验证范围](efficiency.md)

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
