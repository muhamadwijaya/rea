package id.studio3d.app.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

interface Secrets {
    val values: StateFlow<Map<String, String>>
    operator fun get(key: String): String? = values.value[key]?.takeIf { it.isNotBlank() }
    fun put(vararg pairs: Pair<String, String?>)
}

/** Kunci API dan token dienkripsi AES-GCM dengan kunci Android Keystore yang tidak bisa keluar dari ponsel. */
class KeystoreSecrets(context: Context) : Secrets {
    private val file = File(context.noBackupFilesDir, "rahasia.bin")
    private val serializer = MapSerializer(String.serializer(), String.serializer())
    override val values = MutableStateFlow(read())

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
            generateKey()
        }
    }

    private fun read(): Map<String, String> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            AppJson.decodeFromString(serializer, cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString())
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    override fun put(vararg pairs: Pair<String, String?>) {
        val next = values.value.toMutableMap()
        for ((k, v) in pairs) if (v == null) next.remove(k) else next[k] = v
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        file.writeBytes(cipher.iv + cipher.doFinal(AppJson.encodeToString(serializer, next).encodeToByteArray()))
        values.value = next
    }

    private companion object {
        const val ALIAS = "studio3d"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}

object SecretKeys {
    const val OPENROUTER = "openrouter.key"
    const val GEMINI = "gemini.key"
    const val YT_ID = "yt.client_id"; const val YT_SECRET = "yt.client_secret"
    const val YT_REFRESH = "yt.refresh"
    const val TT_KEY = "tt.client_key"; const val TT_SECRET = "tt.client_secret"
    const val TT_REFRESH = "tt.refresh"
    /** Sudah login di jendela TikTok dalam aplikasi. */
    const val TT_WEB = "tt.web"
    const val IG_WEB = "ig.web"
    const val FB_WEB = "fb.web"
    const val META_APP = "meta.app_id"; const val META_SECRET = "meta.app_secret"
    const val META_PAGE = "meta.page_id"; const val META_PAGE_TOKEN = "meta.page_token"
    const val META_PAGE_NAME = "meta.page_name"
    const val META_IG = "meta.ig_id"; const val META_IG_NAME = "meta.ig_name"
}
