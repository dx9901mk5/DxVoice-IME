package com.dx9901mk5.dxvoiceloghelper.shizuku

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.dx9901mk5.dxvoiceloghelper.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class ShizukuStatus(
    val installed: Boolean = false,
    val installedVersion: String = "",
    val binderAlive: Boolean = false,
    val permissionGranted: Boolean = false,
    val uid: Int = -1,
    val apiVersion: Int = -1
) {
    val isReady: Boolean get() = binderAlive && permissionGranted
    val isRoot: Boolean get() = uid == 0
    val privilegeLabel: String
        get() = when {
            !installed -> "尚未安裝 Shizuku"
            !binderAlive -> "Shizuku 服務未啟動"
            !permissionGranted -> "Shizuku 已啟動，尚未授權"
            uid == 0 -> "Shizuku 已就緒（Root 模式・UID 0）"
            else -> "Shizuku 已就緒（無線除錯 Shell・UID $uid）"
        }
}

object ShizukuBridge {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val REQUEST_CODE_SHIZUKU = 2001

    private val initialized = AtomicBoolean(false)
    private lateinit var appContext: Context

    private val _status = MutableStateFlow(ShizukuStatus())
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refreshStatus()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == REQUEST_CODE_SHIZUKU) {
            refreshStatus()
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        if (initialized.compareAndSet(false, true)) {
            runCatching {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
            }
        }
        refreshStatus()
    }

    fun refreshStatus(): ShizukuStatus {
        val ctx = if (::appContext.isInitialized) appContext else return _status.value
        val pkgInfo = runCatching {
            ctx.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        }.getOrNull()
        val installed = pkgInfo != null
        val versionStr = pkgInfo?.versionName.orEmpty()

        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val preV11 = runCatching { if (binderAlive) Shizuku.isPreV11() else true }.getOrDefault(true)
        val granted = runCatching {
            binderAlive && !preV11 && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val uid = runCatching { if (binderAlive) Shizuku.getUid() else -1 }.getOrDefault(-1)
        val apiVer = runCatching { if (binderAlive) Shizuku.getVersion() else -1 }.getOrDefault(-1)

        val current = ShizukuStatus(
            installed = installed,
            installedVersion = versionStr,
            binderAlive = binderAlive,
            permissionGranted = granted,
            uid = uid,
            apiVersion = apiVer
        )
        _status.value = current
        return current
    }

    fun requestPermission(): Boolean {
        val s = refreshStatus()
        if (!s.binderAlive || s.permissionGranted) return s.isReady
        return runCatching {
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            true
        }.getOrDefault(false)
    }

    /**
     * Executes a shell command via Shizuku (shell UID 2000 or root UID 0).
     * Tries Shizuku.newProcess first (concurrent stdout/stderr reading to avoid pipe deadlocks),
     * then falls back to Shizuku UserService if newProcess is unavailable.
     */
    suspend fun runShellWithOutput(
        context: Context,
        command: String,
        timeoutMs: Long = 15_000L
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val s = refreshStatus()
        if (!s.isReady) {
            return@withContext -1 to "Shizuku 未就緒：${s.privilegeLabel}"
        }

        val direct = runViaNewProcess(command, timeoutMs)
        if (direct != null) {
            return@withContext direct
        }

        runViaUserService(context.applicationContext, command, timeoutMs)
    }

    @SuppressLint("PrivateApi")
    private fun runViaNewProcess(command: String, timeoutMs: Long): Pair<Int, String>? {
        return try {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            val process = method.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null
            ) as ShizukuRemoteProcess

            val stdoutRef = AtomicReference("")
            val stderrRef = AtomicReference("")

            val outThread = Thread {
                runCatching {
                    stdoutRef.set(process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                }
            }.apply { isDaemon = true; start() }

            val errThread = Thread {
                runCatching {
                    stderrRef.set(process.errorStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                }
            }.apply { isDaemon = true; start() }

            val exitCode = AtomicReference(-2)
            val waitThread = Thread {
                runCatching { exitCode.set(process.waitFor()) }
            }.apply { isDaemon = true; start() }

            waitThread.join(timeoutMs)
            if (waitThread.isAlive) {
                runCatching { process.destroy() }
                waitThread.join(1000L)
            }
            outThread.join(2000L)
            errThread.join(1000L)
            runCatching { process.destroy() }

            val stdout = stdoutRef.get().orEmpty()
            val stderr = stderrRef.get().orEmpty()
            val combined = buildString {
                if (stdout.isNotBlank()) append(stdout)
                if (stderr.isNotBlank()) {
                    if (isNotEmpty()) appendLine()
                    append(stderr)
                }
            }
            exitCode.get() to combined
        } catch (_: Throwable) {
            null
        }
    }

    private fun runViaUserService(
        appCtx: Context,
        command: String,
        timeoutMs: Long
    ): Pair<Int, String> {
        val resultRef = AtomicReference(-1 to "Shizuku UserService 連線逾時")
        val latch = CountDownLatch(1)
        val mainHandler = Handler(Looper.getMainLooper())

        val args = Shizuku.UserServiceArgs(
            ComponentName(appCtx, ShizukuLogShellService::class.java)
        )
            .daemon(false)
            .processNameSuffix("log_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                Thread {
                    try {
                        val shell = ILogShellService.Stub.asInterface(service)
                        val raw = shell?.runCommandOutput(command).orEmpty()
                        val firstNl = raw.indexOf('\n')
                        if (firstNl > 0) {
                            val code = raw.substring(0, firstNl).trim().toIntOrNull() ?: 0
                            val body = raw.substring(firstNl + 1)
                            resultRef.set(code to body)
                        } else {
                            resultRef.set(0 to raw)
                        }
                    } catch (t: Throwable) {
                        resultRef.set(-1 to "UserService 執行失敗：${t.message}")
                    } finally {
                        runCatching { Shizuku.unbindUserService(args, this, true) }
                        latch.countDown()
                    }
                }.start()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                latch.countDown()
            }
        }

        mainHandler.post {
            runCatching {
                Shizuku.bindUserService(args, connection)
            }.onFailure {
                resultRef.set(-1 to "無法綁定 Shizuku UserService：${it.message}")
                latch.countDown()
            }
        }

        latch.await(timeoutMs.coerceAtLeast(6_000L), TimeUnit.MILLISECONDS)
        return resultRef.get()
    }

    suspend fun tryGrantNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        val (code, _) = runShellWithOutput(
            context,
            "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS",
            timeoutMs = 5_000L
        )
        return code == 0
    }
}
