package com.dx9901mk5.dxvoiceloghelper.shizuku

import android.os.Binder
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel

/**
 * Pure-Kotlin Binder interface for Shizuku UserService (equivalent to AIDL without Windows aidl.exe
 * non-ASCII path issues). Transaction codes match Shizuku's UserService destroy protocol (16777114).
 */
interface ILogShellService : IInterface {
    fun destroy()
    fun runCommandOutput(command: String?): String?

    abstract class Stub : Binder(), ILogShellService {
        init {
            attachInterface(this, DESCRIPTOR)
        }

        override fun asBinder(): IBinder = this

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            return when (code) {
                INTERFACE_TRANSACTION -> {
                    reply?.writeString(DESCRIPTOR)
                    true
                }
                TRANSACTION_DESTROY -> {
                    data.enforceInterface(DESCRIPTOR)
                    destroy()
                    reply?.writeNoException()
                    true
                }
                TRANSACTION_RUN_COMMAND_OUTPUT -> {
                    data.enforceInterface(DESCRIPTOR)
                    val cmd = data.readString()
                    val result = runCommandOutput(cmd)
                    reply?.writeNoException()
                    reply?.writeString(result)
                    true
                }
                else -> super.onTransact(code, data, reply, flags)
            }
        }

        private class Proxy(private val remote: IBinder) : ILogShellService {
            override fun asBinder(): IBinder = remote

            override fun destroy() {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(DESCRIPTOR)
                    remote.transact(TRANSACTION_DESTROY, data, reply, 0)
                    reply.readException()
                } finally {
                    reply.recycle()
                    data.recycle()
                }
            }

            override fun runCommandOutput(command: String?): String? {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                return try {
                    data.writeInterfaceToken(DESCRIPTOR)
                    data.writeString(command)
                    remote.transact(TRANSACTION_RUN_COMMAND_OUTPUT, data, reply, 0)
                    reply.readException()
                    reply.readString()
                } finally {
                    reply.recycle()
                    data.recycle()
                }
            }
        }

        companion object {
            const val DESCRIPTOR = "com.dx9901mk5.dxvoiceloghelper.shizuku.ILogShellService"
            const val TRANSACTION_RUN_COMMAND_OUTPUT = IBinder.FIRST_CALL_TRANSACTION + 0
            const val TRANSACTION_DESTROY = 16777114

            fun asInterface(obj: IBinder?): ILogShellService? {
                if (obj == null) return null
                val iin = obj.queryLocalInterface(DESCRIPTOR)
                return if (iin is ILogShellService) iin else Proxy(obj)
            }
        }
    }
}
