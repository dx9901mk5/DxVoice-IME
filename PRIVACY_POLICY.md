# DxVoice-IME 隱私權政策 / Privacy Policy

**最後更新日期 / Last Updated**: 2027-01-02

[繁體中文](#繁體中文) | [English](#english)

---

<a id="繁體中文"></a>
## 1. 繁體中文

本政策適用於 Android 語音輸入法 **DxVoice-IME**（套件名稱 `com.dx9901mk5.pixelvoiceime`）。

### 1.1 重點摘要

- 開發者不會收到您的錄音、文字或詞庫。App 唯一會自動傳到開發者資料庫的，是用來計算免費體驗期的裝置代碼雜湊值與開始時間（見 1.6）。
- 本應用程式不需註冊帳號，不含廣告，不販售個人資料。
- **語音並非在所有設定下都只在本機處理。** 使用系統語音辨識或您啟用的雲端服務時，語音或文字會傳送給該服務的供應商（詳見 1.3）。

### 1.2 麥克風 (`RECORD_AUDIO`)

- 僅在語音輸入、錄製個人聲紋、您啟動的會議記錄，或您在「影片翻譯」中選擇麥克風收音並按下「開始翻譯」時使用麥克風。預設切換到 DxVoice-IME 後即自動開始收音，可在設定中關閉。
- **影片翻譯**：預設擷取手機上其他 App 播放的聲音（經系統螢幕擷取授權，只取聲音、不錄畫面）；您也可以手動改用手機麥克風收周圍的聲音。收音期間會顯示浮動視窗與系統通知，按「停止」即結束。聲音只用於當次辨識與翻譯，不保存。離線辨識時在本機處理；選用雲端辨識或 Gemini Live Translate 時，聲音會傳送給您選擇的供應商。
- 偵測到密碼輸入框時不收音。
- **會議記錄**：您按下「開始錄音」或「錄螢幕＋聲音」後才開始，期間會顯示系統通知，按「結束並整理」即停止。錄音檔、逐字稿、摘要，以及您選擇錄製的螢幕影片，會保存在 App 內與您選擇的資料夾。錄螢幕前系統會先請您同意；影片包含當時畫面上的所有內容（例如通知），也會收錄手機正在播放的聲音。Android 不允許一般 App 直接讀取通話聲音，通話時只能由麥克風收到擴音的聲音。本 App 不錄製通訊軟體的通話；若您另外安裝 Android CN，並從那裡把錄音檔交給本 App 整理，本 App 會在手機內複製一份使用。您也可以選擇手機裡現成的錄音或影片檔匯入，App 只讀取您選的檔案，不會更動原檔。分辨講話的人只在手機上處理，聲音特徵不儲存、不上傳。只有您選擇雲端辨識或摘要時，錄音或文字才會傳送給您選擇的供應商；螢幕影片不會上傳。
- 語音輸入與影片翻譯的錄音只用於當次辨識，不保存。上傳雲端端點前若需壓縮，會在 App 快取建立暫存音訊檔，壓縮後立即刪除。

另外，開啟「詞庫作為辨識依據」時，您的自定義詞彙也會提供給裝置端系統辨識器作為提示（Android 13 以上）。

### 1.3 語音與文字在哪裡處理

**(1) 裝置端處理**
已下載中英串流語音包並用於中文或英文時，即時辨識在本機執行。SenseVoice / Whisper 離線辨識、CT-Transformer 標點、Qwen2.5 本地修潤與個人聲紋比對也在本機執行。若同時啟用下列雲端功能，結果仍會傳送至雲端。

**(2) 系統語音辨識服務**
未使用上述串流語音包時，只要裝置有系統語音服務，DxVoice-IME 通常會優先使用它（例如 Google 語音服務，或手機製造商內建的服務），即使已下載其他離線語音包也一樣。音訊由該服務處理，**可能傳送到其供應商的伺服器**，適用該供應商的隱私權政策。部分陸版手機的內建服務會改為直接連結已安裝的 Google 語音服務。

**(3) Google Gemini（需自行填入 API Key）**
填入金鑰後，Gemini 修潤預設為啟用。依您選擇的模式，傳送給 Google 的內容包括：
- 辨識出的文字，或錄音音訊（音訊模式）；
- 游標附近的文字（游標前最多 80 字、後最多 40 字），可在設定關閉「參考游標前後上下文」；
- 自定義詞庫與學習到的慣用語（作為拼寫參考，可關閉）；
- 啟用翻譯且本機翻譯失敗時，需翻譯的文字。

**(4) 自訂 OpenAI 相容端點（例如 Groq、OpenAI、DeepSeek、區網自架伺服器）**
只有您選擇此模式時才使用。語音端點會收到錄音音訊（可能在說話途中分段傳送）、語言代碼、詞庫提示，以及游標前最多約 36 字（可關閉上下文）或本次已辨識的文字。文字修潤端點（另行啟用）會收到辨識文字與詞庫提示。

您填寫的是 `http://` 網址時，**傳輸內容未加密**，請僅在信任的區域網路使用。

上述第三方如何保存與使用資料，依其各自的政策與您和他們的約定。

### 1.4 存在您裝置上的資料

| 資料 | 說明 | 如何刪除 |
| --- | --- | --- |
| 設定與鍵盤紀錄 | 偏好設定、上一個使用的鍵盤名稱、懸浮球位置等 | 清除 App 資料或解除安裝 |
| 自定義詞庫與慣用語 | 啟用自動學習（預設開啟）時，App 會比對您在上屏後短時間內的手動修改，並記錄重複出現的英數詞彙 | App 內刪除或關閉自動學習 |
| 個人聲紋（選用） | 僅儲存由錄音計算出的特徵數值，不儲存錄音；不上傳，也不包含在備份中 | App 內清除聲紋 |
| 會議記錄 | 錄音、逐字稿、摘要、筆記，以及您選擇錄製的螢幕影片；同時存一份到您選擇的資料夾 | App 內「移除」只刪除 App 內的資料；資料夾裡的檔案請用檔案管理器刪除 |
| API Key | Gemini 金鑰以加密方式儲存（裝置不支援時退回一般儲存）；自訂端點金鑰儲存在 App 私有空間，未另行加密 | App 內清空欄位或清除 App 資料 |

Android 系統的自動備份不包含設定、詞庫、聲紋、API Key 或體驗期紀錄；唯一可能備份的是舊版 App 留下的兌換碼雜湊值（若有）。

### 1.5 無障礙服務（選用）

僅用於輸入法切換相關功能：
1. 偵測軟鍵盤開啟或關閉，以顯示或隱藏懸浮語音球；
2. 記住您目前使用的鍵盤，以便說完後切回；
3. 點擊懸浮球時切換到 DxVoice-IME，以及語音輸入後切回原鍵盤；
4. 部分機型無法直接切換時，在系統的輸入法選單中尋找並點選 DxVoice-IME。

為完成上述功能，服務需要讀取視窗資訊；第 4 項會短暫讀取系統輸入法選單上的文字。它**不會記錄、儲存或上傳螢幕內容**。

（游標附近文字的讀取是透過輸入法本身，而非無障礙服務，見 1.3。）

### 1.6 其他權限與網路連線

- **懸浮視窗、通知、前景服務、開機啟動、震動**：用於懸浮語音球及其在開機或更新後恢復、影片翻譯與會議記錄的浮動工具列，以及錄音與背景整理。
- **模型下載**：從 GitHub 與 Hugging Face 下載語音與語言模型；翻譯模型由 Google ML Kit 下載。這些服務會看到您的 IP 位址等一般連線資訊。
- **Google ML Kit**：翻譯在本機執行；依 Google 說明，ML Kit 可能向 Google 傳送效能與使用診斷資料。
- **日曆（選用）**：會議記錄會建議可加入的行程。只有您在通知按「添加」並同意日曆權限時，App 才會讀取日曆清單，並把該行程寫入您的日曆；不讀取既有行程，也不上傳。按「編輯後添加」不需要此權限。
- **通話資訊（選用）**：若您使用支援的錄音工具（Android 補強整合 CN）把通話錄音交給本 App，可能一併附上對方號碼、來電或撥出，以及該號碼是否為聯絡人或在封鎖名單。這些資訊與您標記的號碼只存在手機的 App 內，不上傳、不匯出、不寫進診斷紀錄；本 App 不讀取您的聯絡人或通話紀錄。疑似詐騙或推銷的判斷完全在手機上進行，結果可能有誤。只有您按「上網查這個號碼」時，才會用瀏覽器把該號碼送到 Google 搜尋。刪除該筆記錄會一併刪除號碼；標記可在記錄中取消，或清除 App 資料移除。
- **手機內建模型（Gemini Nano）**：部分機型可在手機上寫會議摘要，逐字稿由系統的 Google AICore 在裝置端處理，不上傳。
- **更新檢查**：僅 GitHub 發行版會向 GitHub 查詢新版本；Google Play 版由 Play 商店更新。
- **免費體驗期紀錄**（Google Play 版）：為避免重裝後重新計算體驗期，App 會把裝置代碼（Android ID）經 SHA-256 雜湊後的值，以及 Pro、影片翻譯與會議記錄各自的體驗開始時間（會議記錄自 3.4.97 起記錄），以加密連線存到開發者使用的 Google Cloud Firestore 資料庫（位於台灣）。不含姓名、帳號、錄音或文字，不用於廣告或追蹤。Google 會看到您的 IP 位址等一般連線資訊。這筆紀錄會保留以判斷體驗期是否用過，解除安裝不會刪除；如需刪除請依第 3 節聯絡我們。
- **內購**：由 Google Play 帳單系統處理，本應用程式不接觸您的付款資料。兌換碼由 Google Play 處理。

### 1.7 備份與還原

僅在您主動操作時，寫入您透過系統檔案選擇器指定的位置（本機或 Google 雲端硬碟等）。備份檔**未加密**，包含設定、裝置名稱、端點網址、自定義詞庫與慣用語；**不包含**個人聲紋。API Key 預設**不包含**，只有您打開「一併備份 API 金鑰」時才會以未加密的文字寫入備份檔，並在還原時套用；請妥善保管該檔案。

### 1.8 診斷資料

- App 會在系統日誌寫入技術訊息（例如錯誤代碼、使用的語音服務），並提供僅限系統除錯權限（ADB / Shizuku）讀取的設定摘要，其中不含 API Key 原文、詞庫內容、聲紋或您輸入的文字。
- 您可以在「關於」頁選擇把診斷報告寄給開發者。報告包含裝置型號、Android 與 App 版本、去除敏感資料的設定摘要（可能含端點網址與上一個鍵盤名稱），以及本 App 自己的日誌，並以附件開啟電子郵件草稿。**是否寄出由您決定**，建議寄出前先檢視內容；寄出後開發者會收到報告與您的電子郵件地址，僅用於處理問題。
- 另行安裝的「DxVoice 診斷助手」已停止提供；已安裝的版本僅在您手動啟動時擷取上述類似資料，並開啟電子郵件草稿。
### 1.9 PC 版「影片語音翻譯」（Windows）

- 只在您按下「開始翻譯」後擷取電腦正在播放的聲音，不使用麥克風、不錄畫面，也不儲存聲音或翻譯文字。按「停止」即結束。
- **離線翻譯**：聲音與文字都在您的電腦上處理，不會送出。
- **雲端翻譯**：聲音以加密連線傳到 Google Gemini，使用您自己的 API 金鑰，依 Google 的條款處理。
- API 金鑰以您的 Windows 帳號加密，只存在這台電腦；只有您按「匯出給手機」時才會寫成未加密的檔案。同步時只讀取您指定資料夾裡的手機備份檔。
- 下載語言包，以及開啟程式時和每 6 小時檢查更新（可關閉）時會連到 GitHub，GitHub 會看到您的 IP 位址等一般連線資訊。開發者不會收到您的聲音、文字、金鑰或使用紀錄。

---

<a id="english"></a>
## 2. English

This policy covers the Android voice keyboard **DxVoice-IME** (`com.dx9901mk5.pixelvoiceime`).

### 2.1 Summary

- The developer does not receive your audio, text, or dictionary. The only data the app automatically sends to the developer's database is a hashed device code and start time used to measure the free trial (see 2.6).
- No account, no ads, no sale of personal data.
- **Speech is not processed on-device in every configuration.** When the system speech recognizer or a cloud service you enable is used, audio or text is sent to that provider (see 2.3).

### 2.2 Microphone (`RECORD_AUDIO`)

- **Video translate:** by default it captures sound played by other apps on your phone (with the system screen capture consent; sound only, the screen is not recorded). You can manually switch to the phone microphone to pick up sound around you. A floating window and a system notification are shown while listening, and Stop ends it. Sound is used only for the current recognition and translation and is not stored. Offline recognition runs on your device; with cloud recognition or Gemini Live Translate, the sound is sent to the provider you chose.
- Used only for voice input, voiceprint enrollment, meeting notes you start, and Video translate when you choose a microphone source and tap Start. By default, recording starts as soon as you switch to DxVoice-IME; you can turn this off.
- No recording in password fields.
- **Meeting notes:** recording starts only after you tap Start recording or Record screen and sound, shows a system notification, and ends when you tap Stop. The recording, transcript, summary, and any screen video you choose to record are kept in the app and in the folder you choose. Android asks for your consent before the screen is recorded; the video contains everything shown on screen (such as notifications) and the sound your phone is playing. Android does not let ordinary apps read call audio directly, so during calls only the speakerphone sound picked up by the microphone is recorded. This app does not record calls in messaging apps. If you separately install Android CN and hand one of its recordings to this app, a copy is made on your phone for the notes. You can also import existing audio or video files; the app reads only the files you pick and does not change them. Speakers are told apart on your device only, and voice features are not stored or uploaded. Audio or text is sent to a provider only if you choose cloud transcription or summaries. Screen videos are never uploaded.
- For voice input and Video translate, audio is used for the current request and no recording history is kept. When compression is needed before a cloud upload, a temporary file is created in the app cache and deleted right after.

When the dictionary-as-reference switch is on, your custom words are also given to the on-device system recognizer as hints (Android 13+).

### 2.3 Where speech and text are processed

**(1) On-device.** With the Chinese/English streaming pack installed and used for Chinese or English, live recognition runs on your device. SenseVoice / Whisper offline recognition, CT-Transformer punctuation, Qwen2.5 polishing, and voiceprint matching also run locally. If a cloud feature below is also enabled, results are still sent to the cloud.

**(2) System speech recognizer.** When the streaming pack is not in use and your device has a system speech service, DxVoice-IME normally prefers it (such as Google speech services or a manufacturer's service), even if other offline packs are installed. That service processes your audio and **may send it to its provider's servers** under the provider's privacy policy. On some devices whose built-in service is problematic, the app binds to an installed Google speech service instead.

**(3) Google Gemini (requires your own API key).** Gemini polishing is on by default once a key is saved. Depending on the mode, Google receives:
- the transcript, or the audio itself (audio mode);
- text around the cursor (up to 80 characters before and 40 after), which you can turn off;
- your custom dictionary and learned phrases as spelling hints (can be turned off);
- text to be translated, if translation is on and on-device translation fails.

**(4) Custom OpenAI-compatible endpoints (e.g. Groq, OpenAI, DeepSeek, a LAN server).** Used only if you select this mode. The speech endpoint receives audio (possibly in segments while you speak), the language code, dictionary hints, and either up to about 36 characters before the cursor (can be turned off) or text already recognized in this session. The text-polishing endpoint (enabled separately) receives the transcript and dictionary hints.

If you enter an `http://` address, **traffic is not encrypted**; use it only on a network you trust.

Retention and use by these third parties are governed by their own policies and your agreement with them.

### 2.4 Data stored on your device

| Data | Details | How to delete |
| --- | --- | --- |
| Settings and keyboard memory | Preferences, name of the previously used keyboard, floating button position, etc. | Clear app data or uninstall |
| Custom dictionary and learned phrases | With auto-learning on (default), the app compares manual edits made shortly after text is inserted, and records recurring alphanumeric terms | Delete in the app or turn auto-learning off |
| Voiceprint (optional) | Only numeric features computed from your samples, not the recordings; never uploaded or backed up | Clear the voiceprint in the app |
| Meeting notes | Recordings, transcripts, summaries, your notes, and any screen video you choose to record; a copy is saved in the folder you choose | Remove in the app deletes only the copy in the app; delete the files in your folder with a file manager |
| API keys | The Gemini key is stored encrypted (falls back to regular storage if the device does not support it); custom endpoint keys are kept in app-private storage without additional encryption | Empty the field or clear app data |

Android's automatic system backup does not include settings, dictionary, voiceprint, API keys, or trial records. The only item it may include is a hash of a code redeemed in an older version of the app, if present.

### 2.5 Accessibility Service (optional)

Used only for keyboard-switching features:
1. detect when a soft keyboard opens or closes, to show or hide the floating voice button;
2. remember the keyboard you are using, so the app can switch back after dictation;
3. switch to DxVoice-IME when you tap the button, and back to your keyboard afterwards;
4. on devices that block direct switching, find and tap DxVoice-IME in the system keyboard picker.

These require access to window information; item 4 briefly reads the text of the system keyboard picker. The service **does not log, store, or transmit screen content**.

(Text around the cursor is read through the keyboard itself, not the Accessibility Service; see 2.3.)

### 2.6 Other permissions and network connections

- **Overlay, notifications, foreground service, boot start, vibration**: for the floating button and restoring it after a restart or update, the floating toolbars of Video translate and meeting notes, and recording and background processing.
- **Model downloads**: from GitHub and Hugging Face; translation models are downloaded by Google ML Kit. These services see ordinary connection data such as your IP address.
- **Google ML Kit**: translation runs on-device; according to Google, ML Kit may send performance and usage diagnostics to Google.
- **Calendar (optional)**: meeting notes suggest events you may want to add. Only when you tap Add in the notification and grant calendar access does the app read your list of calendars and write that event. It does not read existing events or upload anything. Edit, then add does not need this permission.
- **Call details (optional)**: if you hand a call recording to this app from a supported recording tool (Android Enhancer CN), it may include the other party's number, whether the call was incoming or outgoing, and whether the number is a contact or blocked. These details and the numbers you mark stay inside the app on your phone. They are not uploaded, exported or written to diagnostic logs, and this app does not read your contacts or call log. The check for possible scam or sales calls runs entirely on your phone and can be wrong. Only when you tap Search this number online is the number sent to Google Search through your browser. Deleting the record deletes its number; marks can be cleared in the record or by clearing the app's data.
- **Built-in phone model (Gemini Nano)**: on supported phones, meeting summaries can be written on the device. The transcript is processed locally by Google AICore and is not uploaded.
- **Update checks**: only the GitHub build queries GitHub; the Google Play build is updated by Play.
- **Free trial record** (Google Play build): so that reinstalling does not restart the trial, the app stores a SHA-256 hash of the device code (Android ID) and the start times of the Pro, Video translate, and meeting notes trials (meeting notes from version 3.4.97) in the developer's Google Cloud Firestore database (located in Taiwan), over an encrypted connection. It contains no name, account, audio, or text, and is not used for ads or tracking. Google sees ordinary connection data such as your IP address. The record is kept to tell whether the trial was used and is not removed when you uninstall; contact us (section 3) to request deletion.
- **Payments**: handled by Google Play Billing; the app never sees your payment details. Promo codes are redeemed through Google Play.

### 2.7 Backup and restore

Written only when you ask, to the location you pick in the system file picker (local or e.g. Google Drive). Backup files are **not encrypted** and include settings, device name, endpoint addresses, custom dictionary, and learned phrases. They **do not include** your voiceprint. API keys are **not included by default**; they are written to the backup file as unencrypted text, and applied on restore, only if you turn on “Include API keys”. Keep that file private.

### 2.8 Diagnostics

- The app writes technical messages to the system log (e.g. error codes, which speech service was used) and offers a settings summary readable only with system debugging permission (ADB / Shizuku). It contains no raw API keys, dictionary contents, voiceprint, or typed text.
- On the About page you can choose to send a diagnostic report to the developer. It contains the device model, Android and app versions, a sanitized settings summary (may include endpoint addresses and the previous keyboard name), and this app's own log, attached to an email draft. **You decide whether to send it**; please review it first. If you send it, the developer receives the report and your email address, used only to handle the issue.
- The separately installed **DxVoice Log Helper** is no longer offered. Existing installations collect similar data only when you start them, then open an email draft.
### 2.9 PC version: Video voice translator (Windows)

- Captures the sound your PC is playing only after you press Start. It does not use the microphone or record the screen, and it does not save audio or translations. Press Stop to end.
- **Offline translation**: audio and text are processed on your PC and are not sent anywhere.
- **Cloud translation**: audio is sent to Google Gemini over an encrypted connection with your own API key, under Google's terms.
- API keys are encrypted with your Windows account and stay on this PC. They are written to an unencrypted file only if you choose to export them to your phone. Sync reads only phone backup files in the folder you pick.
- Downloading language packs and checking for updates (at start and every 6 hours; can be turned off) connect to GitHub, which sees ordinary connection data such as your IP address. The developer does not receive your audio, text, keys, or usage records.

---

## 3. 聯絡方式 / Contact

如有隱私權疑問，請透過 GitHub 專案頁面聯繫開發者。政策有變更時會更新本頁與上方日期。
For privacy questions, contact the developer through the GitHub project. Changes are published on this page with an updated date.

https://github.com/dx9901mk5/DxVoice-IME/issues
