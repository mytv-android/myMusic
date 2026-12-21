package com.github.mytv.music.data.update

import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Build

/** 应用内更新安装的系统策略与状态文案。 */
object UpdateInstallPolicy {
    /**
     * Android 12 以下 PackageInstaller 会话必然要求用户确认，而部分电视 ROM 的安装包管理器
     * 不处理系统给出的确认 Intent（如 CONFIRM_INSTALL）；先交给 ROM 自带安装器更稳妥。
     */
    fun preferSystemInstallerBeforeSession(sdkInt: Int): Boolean =
        sdkInt < Build.VERSION_CODES.S

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /**
     * 只有 Android 12+ 且本应用已经是目标包的 installer of record 时，才有机会不弹确认。
     * 这仍然只是“有机会”：OEM ROM 可以继续要求用户确认。
     */
    fun silentInstallExpected(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
        }.getOrNull()
        return installer == context.packageName
    }

    fun describeStatus(status: Int, message: String): String = when (status) {
        PackageInstaller.STATUS_PENDING_USER_ACTION -> "系统需要你确认本次安装"
        PackageInstaller.STATUS_SUCCESS -> "更新包已安装"
        PackageInstaller.STATUS_FAILURE_BLOCKED ->
            "安装被阻止（可能未开启「安装未知应用」）${message.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()}"
        PackageInstaller.STATUS_FAILURE_ABORTED -> "安装已取消"
        PackageInstaller.STATUS_FAILURE_INVALID -> "安装包无效"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "与已安装版本冲突（包名或签名不一致）"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不足"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "与当前系统不兼容"
        else -> "安装失败${message.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()}"
    }

    /**
     * 只有「会话本身在这台 ROM 上走不通」的失败才值得换成 ROM 自带的系统安装器：
     * 取消、被阻止、笼统失败。安装包无效、签名冲突、空间不足、系统不兼容换哪个安装器都一样。
     */
    fun worthSystemInstallerFallback(status: Int): Boolean = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED,
        PackageInstaller.STATUS_FAILURE_BLOCKED,
        PackageInstaller.STATUS_FAILURE,
        -> true
        else -> false
    }

    fun sha256(bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
