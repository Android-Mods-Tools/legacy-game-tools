# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · 繁體中文 · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

**系統需求** ARM64 版 Android 16（API 36）以上、root 環境、支援 `Xposed API 102` 的框架（例如 Vector）

Legacy Game Tools 是一款相容性模組，用於修復 D4DJ D4U 與 SEKAI 體驗版在現代 Android 啟動即當機的問題。可依遊戲個別啟用，並為 SEKAI 提供防止扣血與縮短等待時間的選項。

## 支援的遊戲

| 遊戲 | 支援版本 | 套件名稱 |
| --- | --- | --- |
| D4DJ D4U（體驗版） | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| SEKAI（體驗版） | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

啟動相容性修復僅套用於上述體驗版中包含的特定 `arm64-v8a` Unity 引擎組建，不適用於同名其他應用程式、正式版或不同引擎組建的版本。

即使尚未安裝遊戲，也可先在 Legacy Game Tools 儲存設定；只要在框架中勾選目標遊戲，安裝後首次啟動即會套用設定。

## 主要功能

### 啟動相容性修復（共通）

舊版 Unity 的記憶體追蹤表在現代 Android 記憶體配置分散時可能耗盡空間並導致當機。本模組僅輔助記錄原表放不下的位址，實際記憶體配置與釋放仍由遊戲本體負責。

### SEKAI 體驗版選項

以下功能僅在 **1.0.0 / code 200005** 且開啟 **使用啟動相容性修復** 時有效，修改將於下次遊戲程序啟動時生效：

- **[兩位英數 BPM ID 讀取](sekai-bpm.md)** 會隨啟動修復自動啟用，使遊戲能讀取 `0A`、`ZZ` 等 ID，不更動 BPM 數值、音符時間或音訊。
- **Live 中防止生命值減少**（預設開啟）僅抑制生命值扣除，保留 Miss 判定、分數、連擊與回復。完整結束歌曲與進入結算畫面尚未於實機確認。[生命值保護詳情](sekai-life.md)

**[縮短標題畫面與 Live 開始等待時間](sekai-flow.md)** 提供兩項可獨立切換的設定（預設皆為開啟），維持資料載入、驗證及音樂與音符同步：

- **點擊略過標題語音**：在標題語音等待或播放時點擊畫面，即可不等待語音播畢直接前進。
- **縮短 Live 開始白色轉場**：省去白色淡入前的等待時間，保留淡入長度與粒子特效；於單人 Live 音訊就緒後確認淡入與遊戲原有轉場皆結束，於下一影格提前結束 6 秒固定等待（無法確認完成時維持原本約 6 秒等待）。

### 介面、外觀與授權

- 各遊戲卡片可事前設定並檢視上次啟動時相容修復是否生效；已安裝遊戲可直接點選 **開啟遊戲** 啟動。
- 於 Material 3 設定畫面開啟 **Material You（Dynamic Color）** 可配合桌布色彩；關閉或不支援時使用標準藍色主題。
- 全螢幕 **開放原始碼授權** 列出本應用程式與各元件授權及歸屬聲明，支援依名稱、授權或 ID 搜尋並複製內文。

## 支援語言

本應用程式支援全部 10 種語言，可透過 Android 13 以上的系統「應用程式語言」設定（`android:localeConfig`）單獨切換顯示語言：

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

## 安全性與效能設計

### 當機保護（CrashGuard）

關閉相容性修復期間的當機不列入計算。開啟時若連續 3 次未能正常完成啟動，下次啟動起會自動暫停該遊戲的相容 Hook。透過 `ApplicationExitInfo` 檢查避免誤判正常程序結束，且距離前次啟動超過 10 分鐘時不計入先前失敗。

當應用程式顯示 **因當機保護而暫停** 時，請點選該遊戲的 **重設當機保護** 並確認，下次啟動遊戲即恢復啟用。當模組、遊戲或系統組建更新時亦會自動解除。

### 動態 Hook 解析與快取

僅在 SEKAI 開啟 **點擊略過標題語音** 時於背景定位 Unity 焦點變更處理函式，並依遊戲 APK、模組版本與系統組建快取結果，快取有效期間不再重新掃描。

### 開機後首次解鎖

使用設定或快取的 Hook 會等待[開機後首次解鎖](first-unlock.md)才進行初始化。利用 Android 解鎖通知，無需輪詢或常駐服務，後續一般鎖定也不會重複初始化。

### 體積最佳化與熱重載

釋出版透過 R8 最佳化程式碼以降低遊戲程序內的 DEX 記憶體用量，並將原生程式庫限定為 `arm64-v8a`、語系資源限定為支援的 10 種語言（`en`、`ja`、`ko`、`zh-rCN`、`zh-rTW`、`ru`、`pt-rBR`、`in`、`tr`、`es`）以縮減 APK 大小。

當遊戲載入原生相容程式庫後會略過熱重載；更新後請完全關閉遊戲再重新開啟。

## 安裝與使用方式

1. 從 [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) 或 [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) 安裝已簽署的釋出版 APK。
2. 於 root 環境開啟 Vector 等支援 `Xposed API 102` 的框架，啟用 Legacy Game Tools 並僅選取上述兩款體驗版（不需選取 SystemUI 或系統框架）。
3. 在 Legacy Game Tools 確認目標遊戲的 **使用啟動相容性修復** 已開啟，並視需要調整 SEKAI 選項。
4. 若遊戲正在執行，請完全關閉後重新啟動。不需修改遊戲 APK、存檔或重新啟動裝置。

**停用方式**：關閉目標遊戲的 **使用啟動相容性修復** 或於框架停用整個模組，重新啟動遊戲即可恢復原始行為，不需刪除遊戲資料。

## 驗證範圍與限制

兩款體驗版的線上服務皆已結束。本模組不恢復伺服器連線，亦不散佈遊戲資料，無法保證連線等待後的進度或完整功能。

於 **Android 17 / Galaxy S26 Ultra** 的實機驗證範圍如下：

| 遊戲 | 已確認行為 |
| --- | --- |
| D4DJ D4U | 啟動至連線等待畫面（Connecting…） |
| SEKAI | 顯示啟動注意事項、播放標題語音時點擊進入 Live 選單、白色轉場後開始 Live。[實機驗證紀錄](sekai-flow-validation.md) |

其他作業系統版本與裝置尚未確認。Legacy Game Tools 為非官方相容性模組，與各遊戲權利人無關。

## 授權與相關文件

Legacy Game Tools 依 [MIT License](../LICENSE) 釋出，未包含遊戲主程式、圖像／音訊或 Unity 程式庫。

### 開發者資料

- [啟動當機原因與相容修復實作](development.md)
- [建置環境](build-environment.md)
- [簽署與釋出流程](releasing.md)
- [CPU／記憶體效率與驗證範圍](efficiency.md)

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
