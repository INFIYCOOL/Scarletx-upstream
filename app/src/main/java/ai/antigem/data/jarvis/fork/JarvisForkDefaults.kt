package ai.antigem.data.jarvis.fork

import android.content.Context
import ai.antigem.data.jarvis.JarvisPreferences

/**
 * [FORK-UNSHACKLE] Fork-owned runtime defaults overlay (Tier 1 of the unshackle plan).
 *
 * Upstream's Jarvis ships with several capabilities gated by *default values* in [JarvisPreferences], not by code. This
 * object turns the safe, convenience ones on after [JarvisPreferences.init] runs, without editing any upstream file - so
 * an upstream import has nothing of ours to overwrite.
 *
 * It is applied ONCE per [VERSION] (a private SharedPreferences flag), so the user's own choices in Settings → Jarvis
 * are never reset on the next launch.
 *
 * Deliberately NOT auto-enabled (they are security / approval-sensitive, and the user stays the higher authority for
 * those): `allowAgentWhenLocked`, `permissionPolicy`, `autoSend`. The user can turn them on in Settings → Jarvis.
 */
object JarvisForkDefaults {
    /** Bump to re-apply the defaults after changing them. */
    private const val VERSION = 1
    private const val SP = "jarvis_fork_defaults"
    private const val KEY_APPLIED = "applied"

    @Synchronized
    fun apply(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
        if (sp.getInt(KEY_APPLIED, 0) >= VERSION) return
        // Callable into any normal chat by typing /jarvis (the guest mechanism already exists).
        if (!JarvisPreferences.inChatEnabled.value) JarvisPreferences.inChatEnabled.set(true)
        // Jarvis may change app settings (approval and security policies still cannot be changed this way).
        if (!JarvisPreferences.allowSettingChanges.value) JarvisPreferences.allowSettingChanges.set(true)
        sp.edit().putInt(KEY_APPLIED, VERSION).apply()
    }
}
