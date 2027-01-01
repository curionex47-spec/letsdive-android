package app.letsdive.helper

import android.graphics.Bitmap
import android.os.Binder
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel
import android.os.RemoteException

/**
 * Fixed-primitive helper surface (v1.7.0) — hand-written Binder
 * protocol with the exact shape AIDL would generate (including the
 * Shizuku destroy transaction 16777114). This is the WHOLE surface:
 * no shell command, no text injection, no settings change can be
 * expressed here, by design. Arguments are validated again inside
 * the helper process before anything acts.
 */
interface ILetsdiveHelper : IInterface {
    fun destroy()
    /** Returns [uid, helperVersion]; uid 2000 = shell, 0 = root. */
    fun ping(): IntArray
    fun injectTap(x: Int, y: Int, screenWidth: Int, screenHeight: Int): Boolean
    fun injectLongPress(
        x: Int, y: Int, holdMillis: Int,
        screenWidth: Int, screenHeight: Int,
    ): Boolean
    fun injectSwipe(
        fromX: Int, fromY: Int, toX: Int, toY: Int,
        durationMillis: Int, screenWidth: Int, screenHeight: Int,
    ): Boolean
    /** Key codes are allowlisted inside the helper. */
    fun injectKey(keyCode: Int): Boolean
    /** Main-display screenshot, or null when blocked (e.g. secure). */
    fun screenshot(): Bitmap?
    fun launchApp(packageName: String): Boolean

    abstract class Stub : Binder(), ILetsdiveHelper {
        init {
            attachInterface(this, DESCRIPTOR)
        }

        override fun asBinder(): IBinder = this

        @Throws(RemoteException::class)
        override fun onTransact(
            code: Int, data: Parcel, reply: Parcel?, flags: Int,
        ): Boolean {
            when (code) {
                INTERFACE_TRANSACTION -> {
                    reply?.writeString(DESCRIPTOR)
                    return true
                }
                TRANSACTION_destroy -> {
                    data.enforceInterface(DESCRIPTOR)
                    destroy()
                    return true
                }
                TRANSACTION_ping -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = ping()
                    reply?.writeNoException()
                    reply?.writeIntArray(result)
                    return true
                }
                TRANSACTION_injectTap -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = injectTap(
                        data.readInt(), data.readInt(),
                        data.readInt(), data.readInt(),
                    )
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                TRANSACTION_injectLongPress -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = injectLongPress(
                        data.readInt(), data.readInt(), data.readInt(),
                        data.readInt(), data.readInt(),
                    )
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                TRANSACTION_injectSwipe -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = injectSwipe(
                        data.readInt(), data.readInt(),
                        data.readInt(), data.readInt(),
                        data.readInt(), data.readInt(), data.readInt(),
                    )
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                TRANSACTION_injectKey -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = injectKey(data.readInt())
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                TRANSACTION_screenshot -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = screenshot()
                    reply?.writeNoException()
                    reply?.writeParcelable(result, 0)
                    return true
                }
                TRANSACTION_launchApp -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = launchApp(data.readString().orEmpty())
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
        }

        companion object {
            fun asInterface(binder: IBinder?): ILetsdiveHelper? {
                if (binder == null) return null
                val local = binder.queryLocalInterface(DESCRIPTOR)
                return if (local is ILetsdiveHelper) local else Proxy(binder)
            }
        }
    }

    private class Proxy(private val remote: IBinder) : ILetsdiveHelper {
        override fun asBinder(): IBinder = remote

        private fun transact(
            code: Int, write: (Parcel) -> Unit,
        ): Parcel {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                write(data)
                remote.transact(code, data, reply, 0)
                reply.readException()
                // Caller reads from a copy; recycle handled there.
                val copy = Parcel.obtain()
                copy.appendFrom(reply, 0, reply.dataSize())
                copy.setDataPosition(0)
                return copy
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

        private fun boolCall(code: Int, write: (Parcel) -> Unit): Boolean {
            val reply = transact(code, write)
            try {
                return reply.readInt() != 0
            } finally {
                reply.recycle()
            }
        }

        override fun destroy() {
            val data = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                remote.transact(TRANSACTION_destroy, data, null, 0)
            } finally {
                data.recycle()
            }
        }

        override fun ping(): IntArray {
            val reply = transact(TRANSACTION_ping) {}
            try {
                return reply.createIntArray() ?: intArrayOf()
            } finally {
                reply.recycle()
            }
        }

        override fun injectTap(
            x: Int, y: Int, screenWidth: Int, screenHeight: Int,
        ): Boolean = boolCall(TRANSACTION_injectTap) {
            it.writeInt(x); it.writeInt(y)
            it.writeInt(screenWidth); it.writeInt(screenHeight)
        }

        override fun injectLongPress(
            x: Int, y: Int, holdMillis: Int,
            screenWidth: Int, screenHeight: Int,
        ): Boolean = boolCall(TRANSACTION_injectLongPress) {
            it.writeInt(x); it.writeInt(y); it.writeInt(holdMillis)
            it.writeInt(screenWidth); it.writeInt(screenHeight)
        }

        override fun injectSwipe(
            fromX: Int, fromY: Int, toX: Int, toY: Int,
            durationMillis: Int, screenWidth: Int, screenHeight: Int,
        ): Boolean = boolCall(TRANSACTION_injectSwipe) {
            it.writeInt(fromX); it.writeInt(fromY)
            it.writeInt(toX); it.writeInt(toY)
            it.writeInt(durationMillis)
            it.writeInt(screenWidth); it.writeInt(screenHeight)
        }

        override fun injectKey(keyCode: Int): Boolean =
            boolCall(TRANSACTION_injectKey) { it.writeInt(keyCode) }

        @Suppress("DEPRECATION")
        override fun screenshot(): Bitmap? {
            val reply = transact(TRANSACTION_screenshot) {}
            try {
                return reply.readParcelable(Bitmap::class.java.classLoader)
            } finally {
                reply.recycle()
            }
        }

        override fun launchApp(packageName: String): Boolean =
            boolCall(TRANSACTION_launchApp) { it.writeString(packageName) }
    }

    companion object {
        const val DESCRIPTOR = "app.letsdive.helper.ILetsdiveHelper"
        const val TRANSACTION_destroy = 16777114
        const val TRANSACTION_ping = IBinder.FIRST_CALL_TRANSACTION + 0
        const val TRANSACTION_injectTap = IBinder.FIRST_CALL_TRANSACTION + 1
        const val TRANSACTION_injectLongPress =
            IBinder.FIRST_CALL_TRANSACTION + 2
        const val TRANSACTION_injectSwipe =
            IBinder.FIRST_CALL_TRANSACTION + 3
        const val TRANSACTION_injectKey = IBinder.FIRST_CALL_TRANSACTION + 4
        const val TRANSACTION_screenshot = IBinder.FIRST_CALL_TRANSACTION + 5
        const val TRANSACTION_launchApp = IBinder.FIRST_CALL_TRANSACTION + 6
    }
}
