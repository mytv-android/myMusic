package com.github.mytv.music.data.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateInstallPolicyTest {
    @Test
    fun sha256MatchesGoldenVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateInstallPolicy.sha256("abc".toByteArray()),
        )
    }

    @Test
    fun installerFailuresHaveActionableMessages() {
        assertTrue(UpdateInstallPolicy.describeStatus(PackageInstaller.STATUS_FAILURE_BLOCKED, "").contains("安装未知应用"))
        assertEquals("安装已取消", UpdateInstallPolicy.describeStatus(PackageInstaller.STATUS_FAILURE_ABORTED, ""))
        assertEquals("存储空间不足", UpdateInstallPolicy.describeStatus(PackageInstaller.STATUS_FAILURE_STORAGE, ""))
        assertEquals("与当前系统不兼容", UpdateInstallPolicy.describeStatus(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, ""))
        assertTrue(UpdateInstallPolicy.describeStatus(PackageInstaller.STATUS_FAILURE, "device locked").contains("device locked"))
    }

    @Test
    fun pendingUserActionIsNotReportedAsFailure() {
        assertEquals("系统需要你确认本次安装", UpdateInstallPolicy.describeStatus(PackageInstaller.STATUS_PENDING_USER_ACTION, ""))
    }

    @Test
    fun legacySdkPrefersSystemInstallerBeforeSession() {
        assertTrue(UpdateInstallPolicy.preferSystemInstallerBeforeSession(30))
        assertFalse(UpdateInstallPolicy.preferSystemInstallerBeforeSession(31))
    }

    @Test
    fun sessionFailuresFallBackToSystemInstallerButFileFailuresDoNot() {
        assertTrue(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_FAILURE_ABORTED))
        assertTrue(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_FAILURE_BLOCKED))
        assertTrue(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_FAILURE))
        assertFalse(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_FAILURE_INVALID))
        assertFalse(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_FAILURE_CONFLICT))
        assertFalse(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_FAILURE_STORAGE))
        assertFalse(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE))
        assertFalse(UpdateInstallPolicy.worthSystemInstallerFallback(PackageInstaller.STATUS_SUCCESS))
    }
}
