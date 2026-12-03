package com.rentalx.playa.data.net

import android.content.Context
import com.rentalx.playa.auth.EncryptedPrefs
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.net.DesyncProxy
import com.rentalx.playa.net.Vless
import com.rentalx.playa.net.VlessEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * The listener's own VLESS key, kept encrypted and applied to the local proxy.
 *
 * A key is a credential: whoever holds it can spend the server's quota. It
 * therefore lives in the same encrypted store as the account tokens, never in a
 * backup, and is never logged. Only [VlessEndpoint.label] - a host and a port -
 * is ever shown on screen.
 */
object VlessStore {

    private const val FILE = "rxplays_vless"
    private const val PLAIN_FILE = "rxplays_vless_plain"
    private const val KEY_LINK = "link"
    private const val KEY_ENABLED = "enabled"

    private val _link = MutableStateFlow("")
    val link = _link.asStateFlow()

    private val _enabled = MutableStateFlow(false)
    val enabled = _enabled.asStateFlow()

    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        val store = EncryptedPrefs.open(context, FILE, PLAIN_FILE)
        prefs = store
        _link.value = store.getString(KEY_LINK, "").orEmpty()
        _enabled.value = store.getBoolean(KEY_ENABLED, false)
        apply()
    }

    /** Validates and stores a key; the returned failure is what the dialog shows. */
    fun save(raw: String): Result<VlessEndpoint> {
        val parsed = Vless.parse(raw)
        parsed.onSuccess {
            _link.value = raw.trim()
            prefs?.edit()?.putString(KEY_LINK, _link.value)?.apply()
            _enabled.value = true
            prefs?.edit()?.putBoolean(KEY_ENABLED, true)?.apply()
            apply()
        }
        return parsed
    }

    fun setEnabled(value: Boolean) {
        val endpoint = Vless.parse(_link.value).getOrNull()
        if (value && endpoint == null) {
            _enabled.value = false
            return
        }
        _enabled.value = value
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
        apply()
    }

    fun clear() {
        _link.value = ""
        _enabled.value = false
        prefs?.edit()?.remove(KEY_LINK)?.putBoolean(KEY_ENABLED, false)?.apply()
        apply()
    }

    /**
     * Opens one tunnel and completes a TLS handshake through it, so the listener
     * learns whether the key actually forwards traffic to the target.
     */
    suspend fun testConnection(): Result<Long> = withContext(Dispatchers.IO) {
        val parsed = Vless.parse(_link.value).getOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Сначала добавьте ключ"))
        val started = System.currentTimeMillis()
        runCatching {
            Vless.connect(parsed, "music.youtube.com", 443).use { tunnel ->
                tunnel.soTimeout = 10_000
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(tunnel, "music.youtube.com", 443, true) as SSLSocket).use { inner ->
                    val params = inner.sslParameters
                    params.serverNames = listOf(SNIHostName("music.youtube.com"))
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    inner.sslParameters = params
                    inner.startHandshake()
                }
            }
            System.currentTimeMillis() - started
        }.onFailure { failure ->
            if (failure is CancellationException) throw failure
        }
    }

    /** Human-readable, key-free description of what is configured. */
    fun describe(): String {
        val endpoint = Vless.parse(_link.value).getOrNull() ?: return "Ключ не добавлен"
        return if (_enabled.value) "Включено: ${endpoint.label}" else "Сохранено: ${endpoint.label}"
    }

    private fun apply() {
        val endpoint = Vless.parse(_link.value).getOrNull()
        val vlessActive = _enabled.value && endpoint != null
        DesyncProxy.configureVless(if (vlessActive) endpoint else null)
        DesyncProxy.setEnabled(vlessActive || AppSettings.dpiBypass.value)
    }
}
