package com.github.mytv.music.data.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.mytv.music.MyMusicApp

/** 自更新替换进程后重新挂回原有后台任务；Application.onCreate 已恢复进程内组件。 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        (context.applicationContext as? MyMusicApp)?.restoreAfterPackageReplaced()
    }
}
