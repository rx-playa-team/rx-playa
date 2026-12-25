package com.rentalx.playa.data.discord

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.RemoteException
import com.discord.socialsdk.rpc.IDiscordRpcCallback
import com.discord.socialsdk.rpc.IDiscordRpcConnection
import com.discord.socialsdk.rpc.IDiscordRpcService
import com.rentalx.playa.data.TrackLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

/**
 * Rich Presence through the Discord app installed on the phone.
 *
 * Discord's Android app exposes the Social SDK's local RPC binder service
 * (Social SDK 1.10+). Bending to it needs no Discord login and no account token:
 * the installed, signed-in Discord app draws the card from the JSON frames this
 * client sends, the same way the desktop client does for games.
 *
 * That is the only way left on Android after Discord began invalidating user
 * tokens whose gateway/REST identity didn't match the client that created them
 * (December 2026). The old WebView-token gateway path is kept as a fallback
 * only for devices that have no Discord app installed.
 */
class DiscordLocalRpc(context: Context) : AutoCloseable {
    data class User(
        val id: String,
        val username: String,
        val name: String,
        val avatarUrl: String?,
    )

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private var service: IDiscordRpcService? = null
    private var connection: IDiscordRpcConnection? = null
    private var bound = false
    private var closed = false
    private var applicationId = 0L

    /** Latest activity the coordinator asked for; replayed as soon as READY arrives. */
    private var lastActivity: JsonObject? = null
    private var hasActivity = false

    @Volatile
    var isReady: Boolean = false
        private set

    var onReady: ((User?) -> Unit)? = null
    var onDisconnected: (() -> Unit)? = null

    private val callback = object : IDiscordRpcCallback.Stub() {
        override fun onFrame(frame: String?) {
            if (frame.isNullOrBlank()) return
            val root = runCatching { json.parseToJsonElement(frame).jsonObject }.getOrNull() ?: return
            when (root["cmd"]?.jsonPrimitive?.contentOrNull) {
                "DISPATCH" -> if (root["evt"]?.jsonPrimitive?.contentOrNull == "READY") {
                    handleReady(root)
                }

                "SET_ACTIVITY" -> if (root["evt"]?.jsonPrimitive?.contentOrNull == "ERROR") {
                    TrackLog.d(
                        "Playa",
                        "Discord local RPC rejected activity: ${root["data"] ?: root}",
                    )
                }

                else -> Unit
            }
        }

        override fun onClose(code: Int, reason: String?) {
            TrackLog.d("Playa", "Discord local RPC closed: $code ${reason.orEmpty()}")
            handleDisconnected()
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = IDiscordRpcService.Stub.asInterface(binder)
            val appId = synchronized(lock) {
                if (closed) return
                service = svc
                applicationId
            }
            if (appId == 0L) return
            try {
                val conn = svc?.connect(appId, RPC_VERSION, callback)
                if (conn == null) {
                    TrackLog.d("Playa", "Discord local RPC handshake rejected")
                    handleDisconnected()
                    return
                }
                var stale: IDiscordRpcConnection? = null
                synchronized(lock) {
                    if (closed || service !== svc) {
                        stale = conn
                    } else {
                        connection = conn
                    }
                }
                stale?.let { runCatching { it.disconnect() } }
            } catch (e: RemoteException) {
                TrackLog.d("Playa", "Discord local RPC connect failed: ${e.message}")
                handleDisconnected()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleDisconnected()
        }
    }

    /** True when one of the known Discord packages exposes the local RPC service. */
    fun start(applicationId: Long) {
        val intent = resolveServiceIntent(appContext)
        if (intent == null) {
            TrackLog.d("Playa", "Discord local RPC unavailable: no Discord RPC service")
            return
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { start(applicationId) }
            return
        }
        var bindFailed = false
        synchronized(lock) {
            if (closed) return
            this.applicationId = applicationId
            if (bound) return
            bound = true
            val ok = runCatching {
                appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!ok) {
                bound = false
                bindFailed = true
            }
        }
        if (bindFailed) TrackLog.d("Playa", "Discord local RPC bind failed")
    }

    /**
     * Publishes [activity] (or clears the card when null). Stores the latest
     * card either way so a READY that arrives afterwards still gets it.
     */
    fun updateActivity(activity: JsonObject?) {
        val conn: IDiscordRpcConnection?
        synchronized(lock) {
            if (closed) return
            hasActivity = activity != null
            lastActivity = activity
            conn = if (isReady) connection else null
        }
        if (conn != null) sendActivity(conn, activity)
    }

    private fun handleReady(root: JsonObject) {
        val user = parseUser(root)
        var conn: IDiscordRpcConnection? = null
        var pending: JsonObject? = null
        var sendPending = false
        synchronized(lock) {
            if (closed) return
            isReady = true
            conn = connection
            if (conn != null && hasActivity) {
                sendPending = true
                pending = lastActivity
            }
        }
        if (sendPending) {
            val target = conn
            val activity = pending
            mainHandler.post { target?.let { sendActivity(it, activity) } }
        }
        mainHandler.post { onReady?.invoke(user) }
    }

    private fun sendActivity(conn: IDiscordRpcConnection, activity: JsonObject?) {
        val frame = buildActivityFrame(activity)
        try {
            conn.sendFrame(frame)
        } catch (e: RemoteException) {
            TrackLog.d("Playa", "Discord local RPC send failed: ${e.message}")
            handleDisconnected()
        } catch (e: RuntimeException) {
            TrackLog.d("Playa", "Discord local RPC send failed: ${e.message}")
        }
    }

    private fun buildActivityFrame(activity: JsonObject?): String {
        val payload = buildJsonObject {
            put("cmd", "SET_ACTIVITY")
            put("nonce", UUID.randomUUID().toString())
            putJsonObject("args") {
                put("pid", Process.myPid())
                if (activity != null) put("activity", activity) else put("activity", JsonNull)
            }
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    private fun handleDisconnected() {
        val notify: Boolean
        synchronized(lock) {
            if (closed) return
            val wasActive = bound || connection != null || service != null || isReady
            connection = null
            service = null
            isReady = false
            unbindLocked()
            notify = wasActive
        }
        if (notify) mainHandler.post { onDisconnected?.invoke() }
    }

    private fun unbindLocked() {
        if (!bound) return
        bound = false
        runCatching { appContext.unbindService(serviceConnection) }
    }

    private fun parseUser(root: JsonObject): User? {
        val data = root["data"] as? JsonObject
        val user = (data?.get("user") as? JsonObject)
            ?: (root["user"] as? JsonObject)
            ?: data?.takeIf { it["username"] != null }
            ?: return null
        val id = user["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val username = user["username"]?.jsonPrimitive?.contentOrNull ?: return null
        // Local RPC without auth answers READY with a placeholder profile
        // ("Discord User" / id 0). It is not the listener's account and must
        // never overwrite the cached real one.
        if (username.isBlank() || username.equals("Discord User", ignoreCase = true) || id == "0") {
            return null
        }
        val name = user["global_name"]?.jsonPrimitive?.contentOrNull ?: username
        val hash = user["avatar"]?.jsonPrimitive?.contentOrNull
        val avatar = when {
            hash.isNullOrBlank() -> null
            hash.startsWith("http") -> hash
            else -> "https://cdn.discordapp.com/avatars/$id/$hash.png"
        }
        return User(id, username, name, avatar)
    }

    override fun close() {
        val conn: IDiscordRpcConnection?
        val shouldClear: Boolean
        synchronized(lock) {
            if (closed) return
            closed = true
            conn = connection
            shouldClear = isReady && hasActivity
            connection = null
            service = null
            isReady = false
            hasActivity = false
            lastActivity = null
            unbindLocked()
        }
        if (conn != null) {
            if (shouldClear) runCatching { conn.sendFrame(buildActivityFrame(null)) }
            runCatching { conn.disconnect() }
        }
    }

    companion object {
        private const val RPC_VERSION = "1"
        private const val ACTION_RPC_SERVICE = "com.discord.socialsdk.rpc.IDiscordRpcService"

        /** Packages known to ship Discord's local Social SDK RPC binder service. */
        private val DISCORD_PACKAGES = listOf(
            "com.discord",
            "com.discord.phoenix",
            "app.revenge",
            "cocobo1.pupu.app",
        )

        /** Whether a Discord package exposing the local RPC service is installed. */
        fun isAvailable(context: Context): Boolean = resolveServiceIntent(context) != null

        private fun resolveServiceIntent(context: Context): Intent? {
            val pm = context.packageManager
            DISCORD_PACKAGES.forEach { pkg ->
                val intent = Intent(ACTION_RPC_SERVICE).setPackage(pkg)
                if (pm.resolveService(intent, 0) != null) return intent
            }
            return null
        }
    }
}
