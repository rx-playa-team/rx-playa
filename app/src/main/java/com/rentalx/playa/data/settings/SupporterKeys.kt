package com.rentalx.playa.data.settings

import android.content.Context
import java.security.MessageDigest
import java.util.Locale

/**
 * Offline verification for supporter keys.
 *
 * Only truncated SHA-256 hashes of the keys are shipped in the APK asset
 * (`supporter_key_hashes.bin`), so the plaintext keys stay private and cannot
 * be extracted from the build. A key is 16 symbols in four groups; spaces and
 * dashes are ignored so typing it either way works.
 */
object SupporterKeys {
    private const val ASSET = "supporter_key_hashes.bin"
    private const val KEY_LENGTH = 16
    private const val HASH_BYTES = 16

    /** Canonical form of a typed key: uppercase letters/digits only. */
    fun normalize(input: String): String =
        input.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    fun isValidKey(context: Context, input: String): Boolean {
        val normalized = normalize(input)
        if (normalized.length != KEY_LENGTH) return false
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.US_ASCII))
        val hashes = runCatching {
            context.assets.open(ASSET).use { it.readBytes() }
        }.getOrNull() ?: return false
        var offset = 0
        while (offset + HASH_BYTES <= hashes.size) {
            var match = true
            for (i in 0 until HASH_BYTES) {
                if (hashes[offset + i] != digest[i]) {
                    match = false
                    break
                }
            }
            if (match) return true
            offset += HASH_BYTES
        }
        return false
    }
}
