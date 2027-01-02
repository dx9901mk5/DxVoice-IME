# DxVoice-IME 更新紀錄 · Changelog

下載與測試請見 [README](README.md)。App 透過 Google Play 發行。
Download and testing links are in the [README](README.md). The app is distributed through Google Play.

---

## 捷徑 App 1.1.1（2026-12-31）
- 文字支援 17 種語言。
- [下載](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/vtlauncher-v1.1.1)
- Text available in 17 languages.

## PC 版 0.3.2（2026-12-31）
- 介面支援 17 種語言，可在「設定」更換。
- [下載](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/pc-v0.3.2)
- Interface available in 17 languages.

## 3.6.1（2027-01-02）
- 支援的錄音工具自動錄完通話後，可直接在背景交給 DxVoice 做摘要，不跳畫面（需要錄音工具也更新；系統不准背景啟動時改用通知）。
- 整理到一半被系統關掉會自動接續，打開 App 時也會接著做；重送沒完成的錄音會繼續整理。
- Automatically recorded calls can be handed over and summarized in the background (the recording tool needs an update too), and interrupted processing resumes by itself.

## 3.6.0（2027-01-02）
- 通話記錄會提醒疑似詐騙或推銷，只在手機上判斷，可能有誤（需搭配 Android 補強整合 CN v3.17.0 以上）。
- 可把號碼標記為正常、推銷或詐騙，下次直接套用。
- 修正點整組會議通知只會打開首頁，以及更新後有時沒有顯示更新項目。
- Call notes warn about possible scam or sales calls, checked only on your phone and not always right (needs Android Enhancer CN v3.17.0 or later). Numbers can be marked. Fixed grouped notifications opening the home page.

## 3.5.0（2027-01-02）
- 會議摘要不用金鑰也能寫：可選離線摘要模型，部分機型可用手機內建的 Gemini Nano（不一定能用，使用時 App 要開在畫面上）。
- 會議整理完成會跳出通知；建議行程可直接添加、編輯後添加或略過。
- 摘要和逐字稿可匯出 Word 檔，匯入的錄音也適用。
- 更新後第一次開啟會顯示更新項目，可關閉，也能在「關於」開回。
- Meeting summaries without a key (offline model, or built-in Gemini Nano on supported phones), notifications with one-tap calendar actions, Word export, and a what's-new window after updates.

## PC 版 0.3.1（2026-12-29）
- 每一句都會唸完，不再略過；落後時加快語速。按「停止」立刻停。
- 修正影片音量偏小時，離線翻譯黏句或漏字；斷句更完整。
- 雲端翻譯換線時不再丟掉翻到一半的句子。
- 新增自動檢查更新（0.3.0 需手動下載一次）。
- [下載](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/pc-v0.3.1)
- Every sentence is spoken in full; offline splitting fixed for quiet videos; built-in update check.

## PC 版 0.3.0（2026-12-29）— 首次發布 / First PC release
- 新增 Windows 版「影片語音翻譯」：即時翻譯電腦正在播放的影片，並用語音唸出來。
- 可用 Gemini 雲端翻譯，或下載語言包後完全離線翻譯。
- 可從手機 App 的備份還原、同步與清除 API 金鑰。
- [下載](https://github.com/dx9901mk5/DxVoice-IME/releases/tag/pc-v0.3.0)
- New Windows video voice translator: cloud (Gemini) or fully offline with downloadable language packs. API keys can be restored and synced from the phone app's backup.

## 3.4.61（2026-12-12）— 正式版 / Production
- 正式版更新為最新內容：雲端分頁單一「雲端 AI 使用方式」選擇、自訂 API 測試連線、預設模型統一。
- Production updated to the latest build: one "Cloud AI mode" choice, custom API connection test, unified default model.

## 3.4.60（2026-12-12，封閉測試）
- 自訂 LLM 模型欄留空時，所有功能統一使用同一個預設模型（deepseek-chat）。
- When the custom LLM model field is blank, every feature now uses the same default model.

## 3.4.59（2026-12-12，封閉測試）
- 雲端分頁重整：單一「雲端 AI 使用方式」選擇（純本機／Gemini／自訂 API），顯示目前實際使用的潤稿與語音辨識。
- 自訂 API 新增「測試修潤連線」，並顯示失敗原因。
- 修正自訂 API 輸入框在部分鍵盤上可能被還原的問題。
- Cloud tab reworked: one "Cloud AI mode" choice; custom API gets a connection test and visible failure reasons.

## 3.4.58（2026-12-10）
- 改善 Android 15 以上的全螢幕（無邊框）顯示。
- Better edge-to-edge display on Android 15 and above.

## 3.4.57（2026-12-10）
- 程式最佳化：App 更小、更快。
- Optimized code: a smaller, faster app.

## 3.4.56（2026-12-10）— 正式版上架 / First public release
- DxVoice-IME 在 Google Play 正式推出：首次使用享 5 天 Pro 免費試用，之後一次買斷解鎖進階功能。
- DxVoice-IME is now on Google Play: 5-day free Pro trial, then a one-time purchase.

## 3.4.55（2026-12-09）
- 全新 App 圖示：立體玻璃質感的麥克風與回轉箭頭，與 Play 商店圖示一致。
- 支援 Android 13 以上的主題圖示（跟隨桌布變色）。
- New app icon: a glassy 3D microphone with a return arrow, matching the Play Store icon.
- Themed icon support on Android 13 and above.

## 3.4.54（2026-12-09）
- 切到輸入法立即開始收音：160ms 離線串流模型還在載入時先錄音暫存，載入完成後自動補上，開頭不漏字。
- 輸入法啟動時就在背景預先載入語音模型，第一次使用更快。
- Recording starts the moment you switch to the keyboard; audio is buffered while the offline model loads, so the first words aren't lost.
- The speech model preloads when the keyboard starts.

## 3.4.53（2026-12-09）
- 自訂 API 改為三選一：不使用／本機語音 + 自訂 API 修潤（推薦）／自訂 API 語音辨識 + 修潤，用法與 Gemini 模式一致。
- 雲端 API 分頁的說明收進各標題旁的「說明」按鈕，設定頁更精簡；頂端顯示目前使用的潤稿與語音辨識。
- Custom API now has three modes like Gemini: off / on-device speech + custom API polish (recommended) / custom API speech recognition + polish.
- Explanations on the Cloud API tab moved into Help buttons; the top shows which polishing and speech recognition are in use.

## 3.4.52（2026-12-09）
- 設定的雲端分頁改為「雲端 API」：可自訂任何 OpenAI 相容服務（OpenAI、Groq、DeepSeek、OpenRouter、Claude、自架伺服器），語音辨識與潤稿可分開選用。
- 新增說明：本地模型與雲端 API 潤稿二選一與優先順序。
- The cloud tab is now "Cloud API": use any OpenAI-compatible service, with separate choices for speech recognition and polishing.

## 3.4.50（2026-12-08）
- 修正：切換英文、日文等介面語言後文字沒有改變。
- 鍵盤收音狀態、錯誤訊息、離線語音包下載進度、懸浮球通知改為跟隨 App 介面語言。
- Fixed: text didn't change after switching the app language; keyboard status, errors, download progress and notifications now follow the app language.

## 3.4.49（2026-12-08）
- 修正：介面語言選擇英文（或任何非「跟隨系統」）時設定頁當機。
- 翻譯目標語言改為收合，點「選擇語言」跳出清單勾選，已勾選排最上方。
- 提醒：泰語等語言離線潤稿請選用 Gemma 3n E2B。
- Fixed a settings crash with non-system UI languages; translation targets are now a collapsible picker.

## 3.4.48（2026-12-08）
- 本地修潤新增 Qwen2.5 1.5B 多語模型（英／日／中），與 Qwen 0.5B、Gemma 3n 三選一。
- Added the on-device Qwen2.5 1.5B multilingual polishing model (English / Japanese / Chinese).

## 3.4.46 – 3.4.47（2026-12-06）
- 新增「個人風格規則」，套用於雲端潤稿，並附使用說明與範例。
- Added personal style rules for cloud polishing.

## 3.4.45（2026-12-06）
- 選取文字後可用語音指令改寫（需雲端 AI）。
- 刪除鍵長按連續刪除；防止雜音持續收音；防止 AI 過度改寫。
- Edit selected text by voice; hold-to-delete; noise watchdog; guard against over-polishing.

---

更早的版本：3.4.10 起的完整功能請見 README。
Earlier versions: see the README for features since 3.4.10.
