package com.dx9901mk5.pixelvoiceime.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * 讀取聯絡人「顯示名稱」作為裝置端語音辨識的提示詞。
 * 只讀名稱、只放記憶體：不寫入磁碟、不進備份或詞庫匯出、不送雲端，也不寫入日誌。
 */
object ContactNameProvider {

    private const val MAX_NAMES = 500
    private const val REFRESH_MS = 10 * 60 * 1000L

    @Volatile
    var names: List<String> = emptyList()
        private set

    @Volatile
    private var loadedAtMs = 0L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun clear() {
        names = emptyList()
        loadedAtMs = 0L
    }

    /** 需在背景執行緒呼叫。 */
    fun refreshIfStale(context: Context, enabled: Boolean) {
        if (!enabled || !hasPermission(context)) {
            clear()
            return
        }
        val now = System.currentTimeMillis()
        if (loadedAtMs != 0L && now - loadedAtMs < REFRESH_MS) return
        runCatching {
            val result = LinkedHashSet<String>()
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                null,
                null,
                // 星號聯絡人優先，超過上限時保留最重要的
                "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext() && result.size < MAX_NAMES) {
                    val name = cursor.getString(0)?.trim().orEmpty()
                    if (name.length in 2..30 && name.any { it.isLetter() } && '@' !in name) {
                        result.add(name)
                    }
                }
            }
            names = result.toList()
            loadedAtMs = now
        }.onFailure { Log.w("DxVoiceDiag", "contact names load failed: ${it.javaClass.simpleName}") }
    }
}
