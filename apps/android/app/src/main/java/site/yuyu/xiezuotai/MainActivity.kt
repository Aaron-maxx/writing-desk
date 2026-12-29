package site.yuyu.xiezuotai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppRoot(vm)
        }
    }

    override fun onStop() {
        super.onStop()
        // 切后台立刻落盘，不等 800ms 防抖；不打印正文或凭据。
        vm.flushEditorAsync()
    }
}
