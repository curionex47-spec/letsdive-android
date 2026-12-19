package app.letsdive

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode

/** Application entry point. Dependency composition stays manual and small. */
class LetsdiveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            // Phase 9: surface main-thread disk/network + leaked objects in
            // debug builds only. penaltyLog, never penaltyDeath: a debug
            // finding must not crash the owner's test session.
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedSqlLiteObjects()
                    .detectLeakedClosableObjects()
                    .detectActivityLeaks()
                    .penaltyLog()
                    .build(),
            )
        }
    }
}
