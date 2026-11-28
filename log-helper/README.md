# DxVoice 診斷助手（DxVoice-LogHelper）

專為協助排查 **[DxVoice-IME](https://github.com/dx9901mk5/DxVoice-IME)** 語音輸入法異常而設計的輕量開源輔助 APK（原始碼與發佈檔統一收錄於 `DxVoice-IME` 專案倉庫）。  
透過 **Shizuku**（免 Root 無線除錯即可）在您手動啟動並復現問題後，一鍵抓取去隱私化的異常 Log 與輸入法設定，直接開啟 Gmail 撰寫草稿寄給開發者（`dx9901mk5@gmail.com`）——**絕不自動寄出，最後是否按下傳送完全由您決定**。

---

## 下載安裝

- **最新診斷助手 Release**：https://github.com/dx9901mk5/DxVoice-IME/releases/tag/log-helper-v1.0.0
- **直接下載 APK**：https://github.com/dx9901mk5/DxVoice-IME/releases/download/log-helper-v1.0.0/DxVoice-LogHelper-v1.0.0.apk

---

## 核心特色

- **由您手動啟動、通知欄一鍵抓取**：點開 App 按「開始偵測 Log」後於通知欄常駐提示，縮小 App 去重現異常，完成後下拉通知欄點擊通知即可立即抓取。
- **自動紀錄 DxVoice-IME 設定與系統狀態**：自動彙整裝置型號、Android 版本、DxVoice-IME 權限／省電白名單／無障礙與音訊框架狀態，並支援免 Root 讀取 DxVoice-IME（v3.4.24+）去隱私化內部設定與離線語言包狀態。
- **直接呼叫 Gmail，寄出按鈕由您選擇**：抓取完成後直接開啟 Gmail 帶入收件人（`dx9901mk5@gmail.com`）、主旨、摘要與 `.txt` 診斷附件，並提供 App 內完整預覽；若裝置未安裝 Gmail 則自動切換系統郵件選單。
- **固定簽章 & GitHub 自動檢查更新**：採用與開發者一致的固定簽章（`SHA-256: 77:41:24:FC:…:7A:69:BF`），開啟 App 自動檢查 `dx9901mk5/DxVoice-IME` 內的 `log-helper-v*` 更新版本，確認後顯示即時下載進度條，下載完成直接進入系統安裝畫面。

---

## 使用步驟（4 步驟完成回報）

1. **安裝並啟動 Shizuku**：使用無線除錯啟動 Shizuku 服務，開啟「DxVoice 診斷助手」點擊 **「一鍵授權 Shizuku」**（Android 13+ 請允許通知權限）。
2. **點擊「開始偵測 Log」**：確認通知欄出現「DxVoice 異常 Log 偵測中」提示後，按 Home 鍵縮小本 App。
3. **重現問題**：切回平常使用的 App（如 LINE、瀏覽器等）啟動 DxVoice-IME 進行操作，讓異常再次出現。
4. **下拉通知欄點擊通知 → Gmail 確認後傳送**：點擊通知後自動透過 Shizuku 抓取問題期間的設定與 Log 並開啟 Gmail 草稿，您可先點擊「預覽內容」確認無任何隱私資料，最後自行點擊 **傳送** 即可。

---

## 隱私安全承諾（不涉及個人隱私）

- **絕不背景偷跑或自動回傳**：僅在您手動按下「開始偵測」並點擊「抓取」時才執行 `logcat` / `dumpsys` 指令。
- **絕不擷取個人敏感資料**：不收集語音內容、輸入文字、剪貼簿、密碼、簡訊、通知內容、聯絡人、自訂詞庫字詞、聲紋向量，亦絕不讀取任何 API Key 原文（僅記錄是否已設定布林狀態，並正則遮罩任何憑證與非開發者 Email）。
- **完全透明由您把關**：生成的診斷檔為純文字 `.txt`，寄出前可在 App 內直接預覽全文，且送出按鈕完全由您親自操作。
