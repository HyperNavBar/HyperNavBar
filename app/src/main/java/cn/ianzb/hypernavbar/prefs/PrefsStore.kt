package cn.ianzb.hypernavbar.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * App 侧统一配置存储。
 *
 * - 物理存储：普通 SharedPreferences
 * - 跨进程：同步镜像到 LSPosed 远程偏好（hook 进程只读）
 */
@Suppress("unused")
object PrefsStore {

    const val PREFS_NAME = "hypernavbar_prefs"

    /** 远程偏好分组名，需与 :hook 的 HookPrefs.GROUP 一致。 */
    const val REMOTE_GROUP = "hypernavbar_remote"

    internal const val KEY_PREFIX = "prefs_key_"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var remote: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun attachRemote(remotePrefs: SharedPreferences?) {
        remote = remotePrefs
        syncToRemote()
    }

    /**
     * 把本地已保存的全部配置同步到远程偏好，确保 hook 进程（含开机后）能读到。
     */
    fun syncToRemote() {
        val target = remote ?: return
        val local = prefs ?: return
        val values = local.all
        target.edit {
            target.all.keys.filter { it.startsWith(KEY_PREFIX) && it !in values }.forEach { remove(it) }
            values.forEach { (storageKey, value) -> writeValue(storageKey, value) }
        }
    }

    fun isRemoteAttached(): Boolean = remote != null

    fun key(key: String): String =
        if (key.startsWith(KEY_PREFIX)) key else KEY_PREFIX + key

    fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs?.getBoolean(key(key), defaultValue) ?: defaultValue

    fun getInt(key: String, defaultValue: Int): Int =
        prefs?.getInt(key(key), defaultValue) ?: defaultValue

    fun getLong(key: String, defaultValue: Long): Long =
        prefs?.getLong(key(key), defaultValue) ?: defaultValue

    fun getFloat(key: String, defaultValue: Float): Float =
        prefs?.getFloat(key(key), defaultValue) ?: defaultValue

    fun getString(key: String, defaultValue: String?): String? =
        prefs?.getString(key(key), defaultValue) ?: defaultValue

    fun getStringSet(key: String, defaultValue: Set<String>): Set<String> =
        prefs?.getStringSet(key(key), defaultValue) ?: defaultValue

    fun put(key: String, value: Any?) {
        val storageKey = key(key)
        applyTo(prefs, storageKey, value)
        applyTo(remote, storageKey, value)
    }

    fun remove(key: String) {
        val storageKey = key(key)
        prefs?.edit { remove(storageKey) }
        remote?.edit { remove(storageKey) }
    }

    fun getAll(): Map<String, Any?> =
        prefs?.all?.mapKeys { it.key.removePrefix(KEY_PREFIX) } ?: emptyMap()

    internal fun isBackupKey(key: String): Boolean = !key.removePrefix(KEY_PREFIX).startsWith("runtime_")

    /** 恢复本地配置并同步到已连接的远程偏好。 */
    internal fun restoreBackup(values: Map<String, Any?>, replace: Boolean) {
        fun restore(target: SharedPreferences?) {
            if (target == null) return
            target.edit {
                if (replace) {
                    target.all.keys.filter { it.startsWith(KEY_PREFIX) && isBackupKey(it) }.forEach { remove(it) }
                }
                values.forEach { (name, value) -> writeValue(key(name), value) }
            }
        }
        restore(prefs)
        restore(remote)
    }

    fun clearAll() {
        prefs?.edit { clear() }
        remote?.edit { clear() }
    }

    private fun applyTo(target: SharedPreferences?, storageKey: String, value: Any?) {
        if (target == null) return
        target.edit { writeValue(storageKey, value) }
    }

    private fun SharedPreferences.Editor.writeValue(storageKey: String, value: Any?) {
        when (value) {
            null -> remove(storageKey)
            is Boolean -> putBoolean(storageKey, value)
            is Int -> putInt(storageKey, value)
            is Long -> putLong(storageKey, value)
            is Float -> putFloat(storageKey, value)
            is Double -> putFloat(storageKey, value.toFloat())
            is String -> putString(storageKey, value)
            is Set<*> -> putStringSet(storageKey, value.filterIsInstance<String>().toSet())
            else -> putString(storageKey, value.toString())
        }
    }
}
