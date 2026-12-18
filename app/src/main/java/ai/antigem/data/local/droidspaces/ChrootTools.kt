package ai.antigem.data.local.droidspaces

import ai.antigem.data.androiddev.AndroidDevManager
import ai.antigem.data.androiddev.AndroidToolInspector
import ai.antigem.data.androiddev.ToolEnvironment
import ai.antigem.data.androiddev.ToolTarget
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.chroot.ChrootSetup
import ai.antigem.data.preferences.AuthPreferences
import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Non-default installations must not use the global AndroidDevManager's active system or IDE. */
internal data class ChrootTools(val install: ChrootInstall) : PackageTools {
    override val account = install.user
    override val target = ToolTarget("AntiGem · ${install.name} · $account · ${install.path}",
        "${ChrootSetup.OPT}/android-sdk", true)

    override fun accepts(env: ToolEnvironment) = env.sdk == target.sdk && env.meta["user"] == account &&
        env.meta["arch"] == "aarch64" && env.meta["osId"] == "ubuntu"

    fun eligible(registered: List<ChrootInstall>, active: ChrootInstall?) =
        install in registered && install.uid > 0 && !install.legacy && active?.path != install.path

    private fun checkTarget() {
        check(!AuthPreferences.currentRemoteMode && !AndroidDevManager.state.value.busy &&
            eligible(ChrootManager.installs.value, ChrootSetup.install()))
    }

    override suspend fun inspect(context: Context) = withContext(Dispatchers.IO) {
        checkTarget()
        val probe = "test \"$(id -u)\" = ${install.uid} || exit 45; exec /bin/bash -s -- ${target.sdk} /usr/lib/jvm"
        val result = ChrootSetup.asUser(context, install, probe, AndroidToolInspector.inspector(context).toByteArray())
        checkTarget()
        check(result.ok)
        requireNotNull(ToolEnvironment.parse(result.out)).also { check(accepts(it)) }
    }

    suspend fun run(context: Context, order: GuestToolOrder, accepted: Boolean, log: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            require(order.tools == this@ChrootTools)
            val file = File.createTempFile("chroot-tools-", ".tgz", context.cacheDir)
            try {
                val hash = order.bundle(context, accepted, file)
                val script = GuestToolBundle.rootInstall(account, install.uid, file.length(), hash)
                checkTarget()
                val result = ChrootSetup.asRoot(context, install, script, timeoutMs = 3_600_000L,
                    stdin = file.readBytes(), onLine = log)
                if (result.ok && !order.verified(inspect(context)))
                    ChrootManager.SuResult(1, emptyList(), ai.antigem.i18n.L.androiddev.tools.checkFailed)
                else result
            } finally {
                file.delete()
            }
        }
}
