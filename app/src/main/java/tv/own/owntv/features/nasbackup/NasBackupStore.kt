package tv.own.owntv.features.nasbackup

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/** Where the backups go, what they hold and how the last one went. */
data class NasBackupConfig(
    val serverId: String? = null,
    val folders: List<String> = emptyList(),
    val profiles: Set<Long> = emptySet(),
    val daily: Boolean = true,
    val hasPassword: Boolean = false,
    val lastAt: Long = 0L,
    val lastFailed: Boolean = false,
) {
    val ready: Boolean get() = serverId != null && hasPassword && profiles.isNotEmpty()
}

/** Kept on this device only. The backup password is sealed with an Android Keystore key, for the daily backup. */
class NasBackupStore(context: Context) {
    private val prefs = context.getSharedPreferences("nas_backup", Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(read())
    val config = _config.asStateFlow()

    /** Names this device in its files, so two devices can share a folder and each tidies only its own. */
    val device: String = prefs.getString(DEVICE, null) ?: run {
        val model = Build.MODEL.orEmpty().filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.take(20).ifEmpty { "device" }
        "$model-${UUID.randomUUID().toString().take(4)}".also { prefs.edit().putString(DEVICE, it).apply() }
    }

    private fun read() = NasBackupConfig(
        serverId = prefs.getString(SERVER, null),
        folders = JSONArray(prefs.getString(FOLDERS, "[]")).let { a -> (0 until a.length()).map(a::getString) },
        profiles = prefs.getStringSet(PROFILES, null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() },
        daily = prefs.getBoolean(DAILY, true),
        hasPassword = prefs.contains(PASSWORD),
        lastAt = prefs.getLong(LAST_AT, 0L),
        lastFailed = prefs.getBoolean(LAST_FAILED, false),
    )

    private inline fun edit(change: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(change).apply()
        _config.value = read()
    }

    fun setFolder(serverId: String, folders: List<String>) = edit { putString(SERVER, serverId); putString(FOLDERS, JSONArray(folders).toString()) }
    fun setProfiles(ids: Set<Long>) = edit { putStringSet(PROFILES, ids.mapTo(HashSet()) { it.toString() }) }
    fun setPassword(password: String) { val sealed = seal(password); edit { putString(PASSWORD, sealed) } }
    fun setDaily(on: Boolean) = edit { putBoolean(DAILY, on) }
    fun succeeded(at: Long) = edit { putLong(LAST_AT, at); putBoolean(LAST_FAILED, false) }
    fun failed() = edit { putBoolean(LAST_FAILED, true) }

    /** Null when none is set, or when the Keystore key is gone: the user then sets it again. */
    fun password(): String? = prefs.getString(PASSWORD, null)?.let { runCatching { unseal(it) }.getOrNull() }

    private fun key(): SecretKey = synchronized(NasBackupStore::class.java) {
        val keys = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build(),
            )
        }.generateKey()
    }

    private fun seal(secret: String): String {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(secret.toByteArray()), Base64.NO_WRAP)
    }

    private fun unseal(blob: String): String {
        val bytes = Base64.decode(blob, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES)) }
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
    }

    private companion object {
        const val SERVER = "server"
        const val FOLDERS = "folders"
        const val PROFILES = "profiles"
        const val DAILY = "daily"
        const val PASSWORD = "password"
        const val LAST_AT = "last_at"
        const val LAST_FAILED = "last_failed"
        const val DEVICE = "device"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "owntv_nas_backup"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
