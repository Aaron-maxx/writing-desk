package site.yuyu.xiezuotai

import android.app.Application
import site.yuyu.xiezuotai.sync.SyncScheduler

/** P1-08：进程启动即注册周期同步；WorkManager 由系统在联网时调度。 */
class WritingDeskApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 正常启动时 WorkManager 的 ContentProvider 已在此前完成初始化；
        // JVM 单测里由测试框架接管初始化，若尚未初始化则留给测试显式初始化，避免整个 Application 崩溃。
        try {
            SyncScheduler.schedule(this)
        } catch (_: IllegalStateException) {
            // WorkManager 未初始化（仅测试环境会出现），不影响应用其余功能
        }
    }
}
