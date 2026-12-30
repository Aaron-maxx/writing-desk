package site.yuyu.xiezuotai

import android.app.Application
import site.yuyu.xiezuotai.sync.SyncScheduler

/** P1-08：进程启动即注册周期同步；WorkManager 由系统在联网时调度。 */
class WritingDeskApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncScheduler.schedule(this)
    }
}
