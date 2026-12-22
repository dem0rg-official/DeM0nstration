package com.archremote.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class DeviceInfo(
    val hostname: String = "Arch Linux",
    val sessionType: String = "wayland",
    val cpuPercent: Int = 0,
    val gpuPercent: Int? = null,
    val cpuTempC: Int? = null,
    val gpuTempC: Int? = null,
    val ramUsedGb: Double = 0.0,
    val ramTotalGb: Double = 0.0,
    val ramPercent: Int = 0,
    val load1m: Double = 0.0,
    val batteryPercent: Int? = null,
)

data class MediaStatus(
    val player: String = "",
    val status: String = "Stopped",
    val artist: String = "",
    val title: String = "Ничего не воспроизводится",
    val volume: Int = 50,
    val muted: Boolean = false,
)

data class QuickAction(
    val id: String,
    val name: String,
    val icon: String,
    val requiresSudo: Boolean,
    val confirm: Boolean,
)

data class InstalledApp(
    val id: String,
    val name: String,
    val icon: String,
)

data class RunningApp(
    val address: String,
    val pid: Int,
    val appClass: String,
    val name: String,
    val title: String,
    val icon: String,
    val workspace: String,
)

data class AppsSnapshot(
    val running: List<RunningApp> = emptyList(),
    val installed: List<InstalledApp> = emptyList(),
)

class ApiClient(
    val baseUrl: String,
    var token: String = "",
    allowSelfSigned: Boolean = false,
    private val context: Context? = null,
    private val bypassVpnForLan: Boolean = true,
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client: OkHttpClient = buildClient(allowSelfSigned)

    private fun isPrivateLanUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        if (host.endsWith(".local")) return true
        return host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun buildClient(allowSelfSigned: Boolean): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)

        // Bind LAN connections directly to the Wi-Fi network so they bypass active VPN tunnels on the phone
        val ctx = context
        if (bypassVpnForLan && ctx != null && isPrivateLanUrl(baseUrl)) {
            runCatching {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                @Suppress("DEPRECATION")
                val wifiNet = cm.allNetworks.firstOrNull { net ->
                    val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                }
                if (wifiNet != null) {
                    builder.socketFactory(wifiNet.socketFactory)
                }
            }
        }

        if (allowSelfSigned) {
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ssl = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(tm), SecureRandom())
            }
            builder.sslSocketFactory(ssl.socketFactory, tm)
            builder.hostnameVerifier { _, _ -> true }
        }
        return builder.build()
    }

    private fun reqBuilder(path: String): Request.Builder {
        val b = Request.Builder().url("$baseUrl$path")
        if (token.isNotEmpty()) b.header("Authorization", "Bearer $token")
        return b
    }

    private fun wsUrl(path: String): String {
        val wsBase = when {
            baseUrl.startsWith("https://") -> "wss://" + baseUrl.removePrefix("https://")
            baseUrl.startsWith("http://") -> "ws://" + baseUrl.removePrefix("http://")
            else -> "wss://$baseUrl"
        }
        val sep = if (path.contains("?")) "&" else "?"
        return "$wsBase$path${sep}token=$token"
    }

    suspend fun login(password: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("password", password).toString().toRequestBody(jsonType)
            val req = Request.Builder().url("$baseUrl/api/auth/login").post(body).build()
            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val detail = runCatching { JSONObject(text).optString("detail") }.getOrDefault("")
                    error(detail.ifEmpty { "Ошибка входа (${res.code})" })
                }
                val tok = JSONObject(text).getString("token")
                token = tok
                tok
            }
        }
    }

    suspend fun getDeviceInfo(): Result<DeviceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(reqBuilder("/api/device/info").get().build()).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                val j = JSONObject(res.body?.string().orEmpty())
                DeviceInfo(
                    hostname = j.optString("hostname", "Arch Linux"),
                    sessionType = j.optString("session_type", "wayland"),
                    cpuPercent = j.optInt("cpu_percent", 0),
                    gpuPercent = if (j.isNull("gpu_percent")) null else j.optInt("gpu_percent"),
                    cpuTempC = if (j.isNull("cpu_temp_c")) null else j.optInt("cpu_temp_c"),
                    gpuTempC = if (j.isNull("gpu_temp_c")) null else j.optInt("gpu_temp_c"),
                    ramUsedGb = j.optDouble("ram_used_gb", 0.0),
                    ramTotalGb = j.optDouble("ram_total_gb", 0.0),
                    ramPercent = j.optInt("ram_percent", 0),
                    load1m = j.optDouble("load_1m", 0.0),
                    batteryPercent = if (j.isNull("battery_percent")) null else j.optInt("battery_percent"),
                )
            }
        }
    }

    suspend fun sendPing(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("message", "Пинг с ArchRemote (Android)").toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/device/ping").post(body).build()).execute().use { res ->
                JSONObject(res.body?.string().orEmpty()).optString("detail", "Отправлено")
            }
        }
    }

    suspend fun getMediaStatus(): Result<MediaStatus> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(reqBuilder("/api/media/status").get().build()).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                parseMedia(JSONObject(res.body?.string().orEmpty()))
            }
        }
    }

    suspend fun controlMedia(action: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("action", action).toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/media/control").post(body).build()).execute().close()
        }
    }

    suspend fun setVolume(level: Int? = null, toggleMute: Boolean = false): Result<MediaStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val j = JSONObject().put("toggle_mute", toggleMute)
            if (level != null) j.put("level", level)
            val body = j.toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/media/volume").post(body).build()).execute().use { res ->
                parseMedia(JSONObject(res.body?.string().orEmpty()))
            }
        }
    }

    suspend fun getClipboard(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(reqBuilder("/api/clipboard").get().build()).execute().use { res ->
                JSONObject(res.body?.string().orEmpty()).optString("text", "")
            }
        }
    }

    suspend fun setClipboard(text: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("text", text).toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/clipboard").post(body).build()).execute().use { res ->
                res.isSuccessful
            }
        }
    }

    suspend fun uploadFile(filename: String, bytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val multi = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", filename, bytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            client.newCall(reqBuilder("/api/files/upload").post(multi).build()).execute().use { res ->
                if (!res.isSuccessful) error("Ошибка загрузки (${res.code})")
                JSONObject(res.body?.string().orEmpty()).optString("path", filename)
            }
        }
    }

    suspend fun getActions(): Result<List<QuickAction>> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(reqBuilder("/api/actions").get().build()).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                val arr: JSONArray = JSONObject(res.body?.string().orEmpty()).optJSONArray("actions") ?: JSONArray()
                List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    QuickAction(
                        id = o.getString("id"),
                        name = o.optString("name", o.getString("id")),
                        icon = o.optString("icon", "⚡"),
                        requiresSudo = o.optBoolean("requires_sudo", false),
                        confirm = o.optBoolean("confirm", false),
                    )
                }
            }
        }
    }

    suspend fun runAction(actionId: String, sudoPassword: String? = null): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
            if (sudoPassword != null) payload.put("sudo_password", sudoPassword)
            val body = payload.toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/actions/$actionId/run").post(body).build()).execute().use { res ->
                JSONObject(res.body?.string().orEmpty())
            }
        }
    }

    suspend fun execCustomCommand(
        command: String,
        requiresSudo: Boolean = false,
        sudoPassword: String? = null,
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("command", command)
                .put("requires_sudo", requiresSudo)
            if (sudoPassword != null) payload.put("sudo_password", sudoPassword)
            val body = payload.toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/actions/exec").post(body).build()).execute().use { res ->
                JSONObject(res.body?.string().orEmpty())
            }
        }
    }

    suspend fun createAction(
        name: String,
        command: String,
        icon: String = "terminal",
        requiresSudo: Boolean = false,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("name", name)
                .put("command", command)
                .put("icon", icon)
                .put("requires_sudo", requiresSudo)
            val body = payload.toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/actions").post(body).build()).execute().use { res ->
                res.isSuccessful
            }
        }
    }

    suspend fun deleteAction(actionId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(reqBuilder("/api/actions/$actionId").delete().build()).execute().use { res ->
                res.isSuccessful
            }
        }
    }

    suspend fun probeOnline(timeoutMs: Long = 2200L): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val fastClient = client.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder().url("$baseUrl/api/auth/status").get().build()
            fastClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun getApps(): Result<AppsSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(reqBuilder("/api/apps").get().build()).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                val root = JSONObject(res.body?.string().orEmpty())
                val runArr = root.optJSONArray("running") ?: JSONArray()
                val instArr = root.optJSONArray("installed") ?: JSONArray()
                val running = List(runArr.length()) { i ->
                    val o = runArr.getJSONObject(i)
                    RunningApp(
                        address = o.optString("address", ""),
                        pid = o.optInt("pid", 0),
                        appClass = o.optString("app_class", ""),
                        name = o.optString("name", ""),
                        title = o.optString("title", ""),
                        icon = o.optString("icon", ""),
                        workspace = o.optString("workspace", ""),
                    )
                }
                val installed = List(instArr.length()) { i ->
                    val o = instArr.getJSONObject(i)
                    InstalledApp(
                        id = o.getString("id"),
                        name = o.optString("name", o.getString("id")),
                        icon = o.optString("icon", ""),
                    )
                }
                AppsSnapshot(running = running, installed = installed)
            }
        }
    }

    suspend fun fetchAppIcon(iconName: String): ByteArray? = withContext(Dispatchers.IO) {
        if (iconName.isBlank()) return@withContext null
        runCatching {
            val enc = Uri.encode(iconName)
            client.newCall(reqBuilder("/api/apps/icon?name=$enc").get().build()).execute().use { res ->
                if (!res.isSuccessful) null else res.body?.bytes()
            }
        }.getOrNull()
    }

    suspend fun launchApp(appId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("id", appId).toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/apps/launch").post(body).build()).execute().use { res ->
                JSONObject(res.body?.string().orEmpty()).optString("detail", "Запущено")
            }
        }
    }

    suspend fun closeApp(address: String, pid: Int): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("address", address).put("pid", pid).toString().toRequestBody(jsonType)
            client.newCall(reqBuilder("/api/apps/close").post(body).build()).execute().use { res ->
                JSONObject(res.body?.string().orEmpty()).optString("detail", "Закрыто")
            }
        }
    }

    fun openWebSocket(path: String, listener: WebSocketListener): WebSocket {
        val req = Request.Builder().url(wsUrl(path)).build()
        return client.newWebSocket(req, listener)
    }

    private fun parseMedia(j: JSONObject) = MediaStatus(
        player = j.optString("player", ""),
        status = j.optString("status", "Stopped"),
        artist = j.optString("artist", ""),
        title = j.optString("title", "Ничего не воспроизводится"),
        volume = j.optInt("volume", 50),
        muted = j.optBoolean("muted", false),
    )
}
