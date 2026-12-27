package com.my.kizzy.gateway.entities

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Gateway opcode 2 (IDENTIFY) payload.
 *
 * Account tokens come from Discord's web login, so the gateway expects the same
 * coherent web identity and nothing else: minimal `{os, browser, device}`
 * properties, no version/build spoofing, no `client_state`, `shard` or
 * `presence`. Discord's gateway anti-abuse rejects mismatched Android/desktop
 * fingerprints with close code 4004 Authentication failed.
 */
@Serializable
data class Identify(
    @SerialName("capabilities")
    val capabilities: Int = 65,
    @SerialName("compress")
    val compress: Boolean = false,
    @SerialName("largeThreshold")
    val largeThreshold: Int = 100,
    @SerialName("properties")
    val properties: Properties,
    @SerialName("token")
    val token: String,
) {
    companion object {
        const val ACCOUNT_OS = "Windows"
        const val ACCOUNT_BROWSER = "Discord Web"
        const val ACCOUNT_DEVICE = "Windows"

        fun String.toIdentifyPayload() = Identify(
            properties = Properties(
                browser = ACCOUNT_BROWSER,
                device = ACCOUNT_DEVICE,
                os = ACCOUNT_OS,
            ),
            token = this,
        )
    }
}

@Serializable
data class Properties(
    @SerialName("browser")
    val browser: String,
    @SerialName("device")
    val device: String,
    @SerialName("os")
    val os: String,
)
