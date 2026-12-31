# DxVoice-IME | 離線 AI 智慧語音輸入法 · Offline AI Voice Keyboard

[繁體中文](#繁體中文) | [English](#english)

---

<a id="繁體中文"></a>
## 🇹🇼 繁體中文

> 本倉庫只發布 **PC 版、更新說明、隱私權政策與輔助檔案**，原始碼不公開。完整更新紀錄見 [CHANGELOG.md](CHANGELOG.md)。

> **專為 Android 手機、平板、摺疊機與 Chromebook 打造的極速離線 AI 語音輸入法。主打「說完自動切回原輸入法」與「跟隨鍵盤的懸浮語音按鈕」，結合 60+ 語系離線辨識、自動標點、Qwen2.5 0.5B 本地修潤與自定義詞庫。**

### 📲 下載

DxVoice-IME 主體 App **只在 Google Play 提供**，GitHub 不提供主體 App 的安裝檔：

https://play.google.com/store/apps/details?id=com.dx9901mk5.pixelvoiceime

<a id="pc"></a>
### 💻 PC 版：影片語音翻譯（Windows）

電腦播放外語影片時，即時翻譯並用語音唸出來，同時把原聲壓低。YouTube、串流、會議或本機影片都可以用。

![PC 版畫面](docs/pc-app.png)

**下載：[DxVideoTranslate.exe](https://github.com/dx9901mk5/DxVoice-IME/releases/download/pc-v0.3.2/DxVideoTranslate.exe)**（免安裝，直接執行）｜[版本說明](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/pc-v0.3.2)

需要 64 位元的 Windows 10 2004 以上或 Windows 11。

| 翻譯方式 | 需要準備 | 特色 |
|---|---|---|
| 雲端：Gemini 即時翻譯 | 自己的 Gemini API 金鑰、網路 | 延遲最短，語音較自然 |
| 離線：英、日、韓、中、粵語影片 | 下載語言包，約 1.4 GB | 不用金鑰，聲音不離開電腦 |
| 離線：其他語言影片（西、法、德、葡、泰、越等） | 下載語言包，約 2.1 GB | 同上 |

**使用步驟**

1. 開啟程式。第一次執行時，Windows 可能顯示「已保護您的電腦」，因為程式沒有購買數位簽章；確認檔案來自本頁後，按「其他資訊」→「仍要執行」。
2. 選「翻譯方式」和「翻譯成」。
3. 離線翻譯：到「離線語言包」按「下載需要的語言包」，可選擇存放在哪個磁碟，下載可中斷再續傳，完成後不需要網路。雲端翻譯：到「API 金鑰」輸入金鑰。
4. 播放影片，按「開始翻譯」。每一句都會唸完再接下一句；按「停止」會立刻停。

**介面語言**：共 17 種，可在「設定」更換。

**更新**：有新版時程式會提示，按「更新」就會下載並重新開啟，可在「設定」關閉。0.3.0 沒有這個功能，請手動下載一次。

**API 金鑰與手機 App 的備份**

- 可以讀取手機 App 的備份檔，還原存過的 API 金鑰；也能指定資料夾（例如 Google 雲端硬碟），每次開啟自動同步。手機備份時要先打開「一併備份 API 金鑰」。
- 金鑰以 Windows 帳號加密存在電腦上，可以刪除單一金鑰或全部清除。

**離線翻譯注意事項**

- 有獨立顯示卡時用顯示卡加速，沒有也能用處理器執行。
- 電腦要有 [Visual C++ 執行階段](https://aka.ms/vs/17/release/vc_redist.x64.exe)，多數電腦已經有。
- 譯文語音使用 Windows 內建語音，目標語言要先在 Windows「設定 → 時間與語言 → 語音」安裝。
- 有版權保護的影片若系統不允許擷取聲音，就無法翻譯。

### 🎬 捷徑 App：影片語音翻說（選用）

從手機側邊欄（例如 vivo）或桌面，一按就開啟影片翻譯浮動視窗。需要 DxVoice-IME 3.4.86 以上。

- **下載**：https://github.com/dx9901mk5/DxVoice-IME/releases/tag/vtlauncher-v1.1.1
- 會自動檢查更新，也可長按圖示選「檢查更新」。已授權 Shizuku 時靜默安裝，否則由系統請您確認。
- 不收音，只會連到 GitHub 檢查與下載更新。1.0.0 沒有更新功能，請手動安裝一次新版。

### 📝 會議記錄（3.4.94 起）

按下錄音就能記錄會議：分辨講話的人、轉成逐字稿、整理摘要與待辦，行程可以加到日曆。也能錄螢幕，或匯入現成的錄音檔與影片。3.4.97 起可免費體驗 5 天，之後一次買斷。

- 分人在手機上處理；轉文字可選離線或雲端，雲端與 AI 摘要使用您自己的 API 金鑰。沒有金鑰時，摘要改用關鍵字挑重點。
- 錄音前請先取得對方同意。

### 📞 LINE、Meet 等通話錄音

DxVoice-IME **只做會議錄音，不錄通訊軟體的通話**。Android 不讓一般 App 讀取通話聲音，在 DxVoice-IME 只能開擴音由麥克風收音，效果看手機而定；戴耳機只會錄到自己。

通話錄音由另一個 App [Android CN（Android-CN-System-Enhancer）](https://github.com/dx9901mk5/Android-CN-System-Enhancer) 負責，需要 [Shizuku](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api)。條件、支援的手機與設定方法請看它的說明，**不保證每支手機都能錄到對方**。

- DxVoice-IME 3.4.95 起，手機裝了 Android CN 時，會議記錄頁會出現開啟它的選項。
- Android CN 支援交接的版本錄完後，可以把錄音檔交給 DxVoice-IME，整理成逐字稿、摘要與行程；行程由您確認後才加到日曆。也可以用「匯入錄音檔」自己選檔案。
- AI 摘要需要自己的 API 金鑰；沒有金鑰時用關鍵字挑重點。

請先取得對方同意，並遵守當地法律。

### 🩺 遇到異常？

診斷功能已整合到主體 App，**不需要另外安裝「DxVoice 診斷助手」，該工具已停止提供**，裝過的可以直接解除安裝。

請在 DxVoice-IME 的設定裡找到 **「寄送 log 給開發者」**，按下後會開啟 Gmail 草稿，由您確認後自行寄出。內容是裝置型號、版本、設定開關與運作紀錄，不含您說過或打過的文字。

### ✨ 核心特色

- **🔄 自動切回原本輸入法（Auto-Return）**：切換至 `DxVoice-IME` 立刻開始語音收音；說完自動修潤標點上屏後，**自動切回原本使用的鍵盤**（支援自訂延遲秒數或手動一鍵切回），讓語音與打字無縫銜接。
- **🟣 懸浮語音捷徑按鈕（Floating Mic Button）**：使用其他輸入法時自動浮現精巧（`28dp`）可拖曳的懸浮麥克風球，點擊免跳選單直接啟動語音收音；摺疊機自動分開記憶外螢幕與內螢幕位置，並可調整透明度。
- **🎙️ 60+ 語系離線語音辨識**：內建 SenseVoice / Whisper 多語離線模型管理、自動標點符號與繁簡中文精準轉換，無網路也能極速輸入。
- **🧠 本地極速小模型與自定義詞庫**：支援裝置端 `Qwen2.5 0.5B` 離線口語錯字修潤、專有名詞詞庫、0ms 即時詞彙替換與手動改字自動學習。
- **🌐 17 種語言介面與平板並排雙欄**：內建 **繁體中文、简体中文、English、日本語等 17 種語言**，免重啟即時切換；平板與 Chromebook 支援左右雙欄並排模式與單欄切換。
- **☁️ 多元雲端端點與一鍵備份還原**：可選配自帶 Gemini API Key 或自架區網 Whisper / DeepSeek / Ollama 端點；支援 Google 雲端硬碟與本機資料夾一鍵備份還原所有設定與自定義詞庫。

### 🙏 開源銘謝與特別感謝

- 開源模型與函式庫：SenseVoice、OpenAI Whisper、CT-Transformer、Qwen2.5-0.5B-Instruct、Sherpa-ONNX、Google MediaPipe Tasks GenAI、AndroidX / Jetpack Compose / Material 3、OkHttp、Apache Commons Compress、Android ICU、Google ML Kit。
- PC 版離線翻譯：SenseVoice（FunASR／阿里巴巴）、Qwen3-ASR、Tencent Hy-MT3、Silero VAD、Sherpa-ONNX、ONNX Runtime、llama.cpp。授權見[語言包頁面](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/pc-offline-v1)。
- **特別感謝協助開發與參與測試人員**：曉東、Kimi！
- **隱私權政策**：[PRIVACY_POLICY.md](PRIVACY_POLICY.md)

---

<a id="english"></a>
## 🇺🇸 English

> This repository only publishes **the PC version, release notes, the privacy policy and helper files**. The source code is not public. See [CHANGELOG.md](CHANGELOG.md) for updates.

> **A fast, on-device AI voice keyboard built for Android phones, tablets, foldables, and Chromebooks. Featuring automatic return to your previous keyboard, a keyboard-aware floating voice shortcut button, 60+ offline speech recognition languages, local Qwen2.5 0.5B polishing, and custom dictionary learning.**

### 📲 Download

The main DxVoice-IME app is available **only on Google Play**. Its installer is not provided on GitHub:

https://play.google.com/store/apps/details?id=com.dx9901mk5.pixelvoiceime

<a id="pc-en"></a>
### 💻 PC version: Video voice translator (Windows)

Translates foreign-language video playing on your PC in real time, speaks the translation aloud and lowers the original sound. Works with YouTube, streaming, meetings and local files. The interface is available in 17 languages.

**Download: [DxVideoTranslate.exe](https://github.com/dx9901mk5/DxVoice-IME/releases/download/pc-v0.3.2/DxVideoTranslate.exe)** (portable, just run it) | [Release notes](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/pc-v0.3.2)

Requires 64-bit Windows 10 version 2004 or later, or Windows 11.

| Mode | What you need | Notes |
|---|---|---|
| Cloud: Gemini live translation | Your own Gemini API key and internet | Lowest delay, more natural voice |
| Offline: English, Japanese, Korean, Chinese, Cantonese video | Language packs, about 1.4 GB | No key; audio never leaves your PC |
| Offline: other languages (Spanish, French, German, Portuguese, Thai, Vietnamese and more) | Language packs, about 2.1 GB | Same as above |

1. Run the app. Windows may show "Windows protected your PC" because the file is not code-signed. After checking that it came from this page, choose "More info" → "Run anyway".
2. Pick the **Translation method** and **Translate to** language. The interface language is under Settings → App language.
3. Offline: open **Offline packs** and choose a drive, then press **Download the packs you need**. Downloads can be resumed. Cloud: enter your key under **API keys**.
4. Play a video and press the start button. Every sentence is spoken in full before the next one; the stop button stops at once.

The app checks GitHub for new versions and asks before updating (turn it off under Settings). Version 0.3.0 cannot update itself, so please download the new version once by hand.

- API keys can be restored or synced from the phone app's backup (turn on "Include API keys" on the phone first). Keys are encrypted with your Windows account and can be removed at any time.
- Offline mode uses your graphics card when available and falls back to the processor. It needs the [Visual C++ runtime](https://aka.ms/vs/17/release/vc_redist.x64.exe) and a Windows voice for the target language.
- Protected video whose audio Windows does not allow apps to capture cannot be translated.

### 🎬 Shortcut app: Video translate (optional)

Opens the floating video translation window from your phone's side panel (vivo, for example) or home screen. Requires DxVoice-IME 3.4.86 or later.

- **Download**: https://github.com/dx9901mk5/DxVoice-IME/releases/tag/vtlauncher-v1.1.1
- Checks for updates automatically, or long-press the icon and choose "Check for updates". Updates install silently when Shizuku is authorized; otherwise Android asks you to confirm.
- It does not record audio and only connects to GitHub to check for and download updates. Version 1.0.0 cannot update itself, so please install the new version once by hand.

### 📝 Meeting notes (from 3.4.94)

Tap record to capture a meeting: it tells speakers apart, writes a transcript, and lists a summary and to-dos, and events can be added to your calendar. You can also record the screen or import existing audio and video files. From 3.4.97 it is free for 5 days, then a one-time purchase.

- Speakers are told apart on your phone. Transcription can be offline or cloud; cloud transcription and AI summaries use your own API key. Without a key, key points are picked by keywords.
- Get consent before recording.

### 📞 Recording LINE, Meet and other calls

DxVoice-IME **records meetings only, not calls in messaging apps**. Android does not let ordinary apps read call audio, so in DxVoice-IME you can only turn on speakerphone and use the microphone, and results depend on the phone. With headphones only your voice is recorded.

Call recording is done by a separate app, [Android CN (Android-CN-System-Enhancer)](https://github.com/dx9901mk5/Android-CN-System-Enhancer), which needs [Shizuku](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api). See its page for requirements, supported phones and setup. **Recording the other side is not guaranteed on every phone.**

- From DxVoice-IME 3.4.95, the meeting notes page shows an option to open Android CN when it is installed.
- Versions of Android CN that support it can hand a finished recording to DxVoice-IME for a transcript, summary and events. Events are added to your calendar only after you confirm. You can also pick files yourself with "Import recording".
- AI summaries need your own API key; without one, key points are picked by keywords.

Get consent first and follow your local laws.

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
- PC offline translation: SenseVoice (FunASR / Alibaba), Qwen3-ASR, Tencent Hy-MT3, Silero VAD, Sherpa-ONNX, ONNX Runtime, and llama.cpp. Licenses are on the [language pack page](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/pc-offline-v1).
- **Special Thanks** to co-development & testing contributors: **XiaoDong (曉東)** and **Kimi**!
- **Privacy Policy**: [PRIVACY_POLICY.md](PRIVACY_POLICY.md)

---

## 🛠️ Build from Source

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot"
.\gradlew.bat assemblePlayRelease bundlePlayRelease --no-daemon
```
