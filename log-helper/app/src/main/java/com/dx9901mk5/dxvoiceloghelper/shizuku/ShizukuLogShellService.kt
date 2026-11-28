package com.dx9901mk5.dxvoiceloghelper.shizuku

import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged process (shell UID 2000 or root UID 0) as a fallback
 * when Shizuku.newProcess is unavailable on a device/Shizuku version.
 */
class ShizukuLogShellService : ILogShellService.Stub() {

    override fun runCommandOutput(command: String?): String {
        if (command.isNullOrBlank()) return "ERR: empty command"
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val out = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val code = process.waitFor()
            // Keep payload safely below Binder 1MB transaction limit (retain latest tail if truncated)
            val safeOut = if (out.length > MAX_BINDER_CHARS) {
                "[truncated to latest tail]\n" + out.takeLast(MAX_BINDER_CHARS)
            } else {
                out
            }
            "$code\n$safeOut"
        } catch (t: Throwable) {
            "-1\nERR: ${t.message}"
        }
    }

    override fun destroy() {
        exitProcess(0)
    }

    companion object {
        private const val MAX_BINDER_CHARS = 360_000
    }
}
