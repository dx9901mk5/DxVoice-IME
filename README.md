# DxVoice-IME | 離線 AI 智慧語音輸入法 · Offline AI Voice Keyboard

[繁體中文](#繁體中文) | [English](#english)

---

<a id="繁體中文"></a>
## 🇹🇼 繁體中文

> 本倉庫只發布 **更新說明、隱私權政策與輔助檔案**，App 原始碼不公開。完整更新紀錄見 [CHANGELOG.md](CHANGELOG.md)。

> **專為 Android 手機、平板、摺疊機與 Chromebook 打造的極速離線 AI 語音輸入法。主打「說完自動切回原輸入法」與「跟隨鍵盤的懸浮語音按鈕」，結合 60+ 語系離線辨識、自動標點、Qwen2.5 0.5B 本地修潤與自定義詞庫。**

### 📲 下載

DxVoice-IME 主體 App **只在 Google Play 提供**，GitHub 不提供主體 App 的安裝檔：

https://play.google.com/store/apps/details?id=com.dx9901mk5.pixelvoiceime

### 🎬 捷徑 App：影片語音翻說（選用）

從手機側邊欄（例如 vivo）或桌面，一按就開啟影片翻譯浮動視窗。需要 DxVoice-IME 3.4.86 以上。

- **下載**：https://github.com/dx9901mk5/DxVoice-IME/releases/tag/vtlauncher-v1.1.0
- 會自動檢查更新，也可長按圖示選「檢查更新」。已授權 Shizuku 時靜默安裝，否則由系統請您確認。
- 不收音，只會連到 GitHub 檢查與下載更新。1.0.0 沒有更新功能，請手動安裝一次 1.1.0。

### 🩺 遇到異常？

診斷功能已整合到主體 App，**不需要另外安裝「DxVoice 診斷助手」，該工具已停止提供**，裝過的可以直接解除安裝。

請在 DxVoice-IME 的設定裡找到 **「寄送 log 給開發者」**，按下後會開啟 Gmail 草稿，由您確認後自行寄出。內容是裝置型號、版本、設定開關與運作紀錄，不含您說過或打過的文字。

### ✨ 核心特色

- **🔄 自動切回原本輸入法（Auto-Return）**：切換至 `DxVoice-IME` 立刻開始語音收音；說完自動修潤標點上屏後，**自動切回原本使用的鍵盤**（支援自訂延遲秒數或手動一鍵切回），讓語音與打字無縫銜接。
- **🟣 懸浮語音捷徑按鈕（Floating Mic Button）**：使用其他輸入法時自動浮現精巧（`28dp`）可拖曳的懸浮麥克風球，點擊免跳選單直接啟動語音收音；摺疊機自動分開記憶外螢幕與內螢幕位置，並可調整透明度。
- **🎙️ 60+ 語系離線語音辨識**：內建 SenseVoice / Whisper 多語離線模型管理、自動標點符號與繁簡中文精準轉換，無網路也能極速輸入。
- **🧠 本地極速小模型與自定義詞庫**：支援裝置端 `Qwen2.5 0.5B` 離線口語錯字修潤、專有名詞詞庫、0ms 即時詞彙替換與手動改字自動學習。
- **🌐 四語介面與平板並排雙欄**：內建 **繁體中文／简体中文／English／日本語** 免重啟即時切換；平板與 Chromebook 支援左右雙欄並排模式與單欄切換。
- **☁️ 多元雲端端點與一鍵備份還原**：可選配自帶 Gemini API Key 或自架區網 Whisper / DeepSeek / Ollama 端點；支援 Google 雲端硬碟與本機資料夾一鍵備份還原所有設定與自定義詞庫。

### 🙏 開源銘謝與特別感謝

- 開源模型與函式庫：SenseVoice、OpenAI Whisper、CT-Transformer、Qwen2.5-0.5B-Instruct、Sherpa-ONNX、Google MediaPipe Tasks GenAI、AndroidX / Jetpack Compose / Material 3、OkHttp、Apache Commons Compress、Android ICU、Google ML Kit。
- **特別感謝協助開發與參與測試人員**：曉東、Kimi！
- **隱私權政策**：[PRIVACY_POLICY.md](PRIVACY_POLICY.md)

---

<a id="english"></a>
## 🇺🇸 English

> This repository only publishes **release notes, the privacy policy and helper files**. The app source code is not public. See [CHANGELOG.md](CHANGELOG.md) for updates.

> **A fast, on-device AI voice keyboard built for Android phones, tablets, foldables, and Chromebooks. Featuring automatic return to your previous keyboard, a keyboard-aware floating voice shortcut button, 60+ offline speech recognition languages, local Qwen2.5 0.5B polishing, and custom dictionary learning.**

### 📲 Download

The main DxVoice-IME app is available **only on Google Play**. Its installer is not provided on GitHub:

https://play.google.com/store/apps/details?id=com.dx9901mk5.pixelvoiceime

### 🎬 Shortcut app: Video translate (optional)

Opens the floating video translation window from your phone's side panel (vivo, for example) or home screen. Requires DxVoice-IME 3.4.86 or later.

- **Download**: https://github.com/dx9901mk5/DxVoice-IME/releases/tag/vtlauncher-v1.1.0
- Checks for updates automatically, or long-press the icon and choose "Check for updates". Updates install silently when Shizuku is authorized; otherwise Android asks you to confirm.
- It does not record audio and only connects to GitHub to check for and download updates. Version 1.0.0 cannot update itself, so please install 1.1.0 once by hand.

### 🩺 Something not working?

Diagnostics are now built into the main app. **The separate DxVoice Log Helper is no longer needed or offered**, and you can uninstall it.

In the DxVoice-IME settings, find **"Send log to developer"**. It opens a Gmail draft that you review and send yourself. It contains the device model, versions, settings and app activity, never what you said or typed.

### ✨ Key Features

- **🔄 Auto-Return to Previous Keyboard**: Immediately starts listening when switched in, polishes punctuation and typos, commits text, and **automatically switches right back to your previous keyboard** (configurable delay or manual return).
- **🟣 Floating Voice Shortcut Button**: Displays a compact (`28dp`), draggable floating mic button automatically whenever another keyboard is open—tap once to jump straight into voice typing without opening the IME picker. Remembers outer & inner screen positions separately on foldables.
- **🎙️ 60+ Offline Speech Recognition Languages**: Powered by on-device SenseVoice / Whisper models with offline auto-punctuation and Traditional/Simplified Chinese conversion.
- **🧠 On-Device Fast LLM & Custom Dictionary**: Offline `Qwen2.5 0.5B` text refinement, custom proper-noun vocabulary, 0ms instant text replacements, and automatic habit learning from manual edits.
- **🌐 4-Language UI & Adaptive Tablet Split-View**: Instant zero-restart UI switching (**繁體中文 / 简体中文 / English / 日本語**) plus side-by-side two-pane layout for tablets and Chromebooks.
- **☁️ Flexible Cloud Endpoints & One-Tap Backup**: Optional BYOK Gemini API or self-hosted LAN Whisper / DeepSeek / Ollama endpoints; one-tap backup & restore of all settings and custom dictionaries to Google Drive or local folders.

### 🙏 Open-Source Credits & Special Thanks

- Built with SenseVoice, OpenAI Whisper, CT-Transformer, Qwen2.5-0.5B-Instruct, Sherpa-ONNX, Google MediaPipe Tasks GenAI, AndroidX / Jetpack Compose / Material 3, OkHttp, Apache Commons Compress, Android ICU, and Google ML Kit.
- **Special Thanks** to co-development & testing contributors: **XiaoDong (曉東)** and **Kimi**!
- **Privacy Policy**: [PRIVACY_POLICY.md](PRIVACY_POLICY.md)

---

## 🛠️ Build from Source

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot"
.\gradlew.bat assemblePlayRelease bundlePlayRelease --no-daemon
```
