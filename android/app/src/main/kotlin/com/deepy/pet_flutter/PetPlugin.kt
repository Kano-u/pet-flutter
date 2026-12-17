package com.deepy.pet_flutter

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.deepy.pet_flutter.data.ImportResult
import com.deepy.pet_flutter.data.PetImporter
import com.deepy.pet_flutter.data.PetLibrary
import com.deepy.pet_flutter.data.PetPrefs
import com.deepy.pet_flutter.overlay.McpStatus
import com.deepy.pet_flutter.overlay.PetOverlayService
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Dart ↔ 原生桥（channel `deepy/pet`）。PetPrefs（SharedPreferences）仍是唯一真源：
 * Dart 读快照、写单键，原生负责副作用（刷新悬浮窗/起停服务/MCP）并把新快照回推。
 * 悬浮窗引擎与 MCP server 全部复用 D:\2\pet，一行不改。
 */
class PetPlugin(private val activity: Activity) : MethodChannel.MethodCallHandler {
    private val prefs = PetPrefs(activity)
    private var channel: MethodChannel? = null

    /** Per activity: the handler acts on this activity, so it goes with it (see cleanUpFlutterEngine). */
    fun attach(messenger: BinaryMessenger) {
        val c = MethodChannel(messenger, CHANNEL)
        c.setMethodCallHandler(this)
        channel = c
    }

    fun detach() {
        channel?.setMethodCallHandler(null)
        channel = null
    }

    /** Menu items on the floating pet open the app with this extra (same as D:\2\pet). */
    fun handleScrollExtra(intent: Intent?) {
        val target = intent?.getStringExtra(MainActivity.EXTRA_SCROLL_TO) ?: return
        channel?.invokeMethod("scrollTarget", target)
    }

    /** Mirror of PetSettingsView.onResume: resolve the persisted enable request, keep the service alive. */
    fun onActivityResumed() {
        resolvePendingPermission()
        if (prefs.overlayEnabled && Settings.canDrawOverlays(activity)) {
            PetOverlayService.start(activity)
        }
        // 回到前台时总刷新一次快照：悬浮窗权限可能在系统设置里被改过。
        pushSnapshot()
        // 部分 ROM（如 ColorOS）在 onResume 之后才把授权写进去，稍后再核对。
        settlePermission(350)
        settlePermission(1000)
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun settlePermission(delayMs: Long) {
        main.postDelayed({
            try {
                if (resolvePendingPermission()) return@postDelayed
                if (prefs.overlayEnabled && Settings.canDrawOverlays(activity)) PetOverlayService.start(activity)
                pushSnapshot()
            } catch (_: Throwable) {
                // Activity 已销毁：无须更新。
            }
        }, delayMs)
    }

    fun onActivityStarted() {
        PetOverlayService.setAppForeground(activity, true)
    }

    fun onActivityStopped() {
        if (!activity.isChangingConfigurations) {
            PetOverlayService.setAppForeground(activity, false)
        }
    }

    // ---- enable flow (mirror of PetSettingsView) ----

    fun resolvePendingPermission(): Boolean {
        if (!prefs.pendingEnable) return false
        if (Settings.canDrawOverlays(activity)) {
            prefs.pendingEnable = false
            prefs.overlayEnabled = true
            requestNotificationPermissionIfNeeded()
            PetOverlayService.start(activity)
            pushSnapshot()
            return true
        }
        // 还没授权：保留 pendingEnable 等稍后的 settlePermission 再核对，
        // 否则授权晚到一步就会被永久当成「未授权」。
        prefs.overlayEnabled = false
        pushSnapshot()
        return false
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            activity,
            android.Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(activity, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    // ---- MethodChannel handler ----

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        try {
            when (call.method) {
                "prefs.get" -> result.success(snapshot())
                "prefs.set" -> {
                    applyPref(call.argument<String>("key"), call.argument<Any>("value"))
                    result.success(snapshot())
                }
                "packs.list" -> result.success(listPacks())
                "packs.sheet" -> {
                    val bytes = readSheet(call.argument<String>("id")!!, call.argument<String>("name")!!)
                    result.success(bytes)
                }
                "packs.import" -> result.success(importPack(call.arguments as ByteArray))
                "packs.delete" -> {
                    val id = call.argument<String>("id")!!
                    val ok = PetLibrary.deleteImported(activity, id)
                    if (ok) PetOverlayService.refresh(activity, reloadPack = true)
                    result.success(ok)
                }
                "overlay.canHost" -> result.success(Settings.canDrawOverlays(activity))
                "overlay.openPermissionSettings" -> {
                    prefs.pendingEnable = true
                    pushSnapshot()
                    if (!openOverlaySettings()) {
                        prefs.pendingEnable = false
                        result.error("no_settings", activity.getString(R.string.overlay_settings_missing), null)
                        return
                    }
                    result.success(null)
                }
                "overlay.requestNotificationPermission" -> {
                    requestNotificationPermissionIfNeeded()
                    result.success(null)
                }
                "mcp.status" -> result.success(mcpSnapshot())
                "app.setForeground" -> {
                    PetOverlayService.setAppForeground(activity, call.argument<Boolean>("foreground") == true)
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "channel error on ${call.method}", t)
            result.error("native", t.message ?: t.javaClass.simpleName, null)
        }
    }

    /** Applies one pref key with the same side effects PetSettingsView used to do directly. */
    private fun applyPref(key: String?, args: Any?) {
        when (key) {
            "packId" -> {
                prefs.packId = args as String
                PetOverlayService.refresh(activity, reloadPack = true)
            }
            "sizeKey" -> {
                prefs.sizeKey = args as String
                PetOverlayService.refresh(activity)
            }
            "customDp" -> {
                prefs.customDp = (args as Number).toFloat()
                PetOverlayService.refresh(activity)
            }
            "quiet" -> {
                prefs.quiet = args as Boolean
                PetOverlayService.refresh(activity)
            }
            "fade" -> {
                prefs.fade = args as Boolean
                PetOverlayService.refresh(activity)
            }
            "autoTuck" -> {
                prefs.autoTuck = args as Boolean
                PetOverlayService.refresh(activity)
            }
            "roamEnabled" -> {
                prefs.roamEnabled = args as Boolean
                PetOverlayService.refresh(activity)
            }
            "agentEnabled" -> {
                prefs.agentEnabled = args as Boolean
                PetOverlayService.refreshMcp(activity)
                // MCP server 起停是异步的（Service 收到 intent 后才绑定端口），稍后再推状态给 UI。
                main.postDelayed({ pushSnapshot() }, 300)
                main.postDelayed({ pushSnapshot() }, 900)
            }
            "overlayEnabled" -> {
                val on = args as Boolean
                prefs.overlayEnabled = on
                if (on) {
                    if (Settings.canDrawOverlays(activity)) {
                        prefs.pendingEnable = false
                        PetOverlayService.start(activity)
                    } else {
                        prefs.pendingEnable = true
                        openOverlaySettings()
                    }
                } else {
                    prefs.pendingEnable = false
                    PetOverlayService.stop(activity)
                }
            }
            "unhide" -> {
                prefs.unhide()
                PetOverlayService.refresh(activity)
            }
            else -> Log.w(TAG, "unknown pref key $key")
        }
        pushSnapshot()
    }

    /** Opens the system overlay-permission page for this app; false when the system has none. */
    private fun openOverlaySettings(): Boolean = try {
        activity.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}")),
        )
        true
    } catch (_: Exception) {
        try {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            true
        } catch (_: Exception) {
            false
        }
    }

    // ---- snapshots ----

    /** Full mirror of PetPrefs plus what the UI needs to decide states (canHost, MCP). */
    private fun snapshot(): Map<String, Any> = buildMap {
        put("packId", prefs.packId)
        put("sizeKey", prefs.sizeKey)
        put("customDp", prefs.customDp.toDouble())
        put("quiet", prefs.quiet)
        put("fade", prefs.fade)
        put("autoTuck", prefs.autoTuck)
        put("roamEnabled", prefs.roamEnabled)
        put("overlayEnabled", prefs.overlayEnabled)
        put("agentEnabled", prefs.agentEnabled)
        put("hiddenUntil", prefs.hiddenUntil.toDouble())
        put("canHost", Settings.canDrawOverlays(activity))
        put("mcp", mcpSnapshot())
    }

    private fun mcpSnapshot(): Map<String, Any?> = when (val s = PetOverlayService.mcpStatus()) {
        is McpStatus.Running -> mapOf("state" to "running", "port" to s.port)
        is McpStatus.Failed -> mapOf("state" to "failed", "reason" to s.reason)
        else -> mapOf("state" to "stopped")
    }

    private fun pushSnapshot() {
        val c = channel ?: return
        activity.runOnUiThread { c.invokeMethod("prefsChanged", snapshot()) }
    }

    // ---- packs ----

    private fun listPacks(): List<Map<String, Any?>> = PetLibrary.list(activity).map { e ->
        mapOf(
            "id" to e.id,
            "name" to e.name,
            "builtin" to e.builtin,
            "json" to packJson(e.id),
        )
    }

    /** pack.json text: built-ins live in assets, imports in filesDir (same lookup as PetLibrary.load). */
    private fun packJson(id: String): String? = try {
        if (PetLibrary.isBuiltin(id)) {
            activity.assets.open("pets/$id/pack.json").use { it.readBytes().toString(Charsets.UTF_8) }
        } else {
            val f = File(activity.filesDir, "pets/$id/pack.json")
            if (f.isFile) f.readText() else null
        }
    } catch (_: Exception) {
        null
    }

    private fun readSheet(id: String, name: String): ByteArray = try {
        if (PetLibrary.isBuiltin(id)) {
            activity.assets.open("pets/$id/$name").use { it.readBytes() }
        } else {
            File(activity.filesDir, "pets/$id/$name").readBytes()
        }
    } catch (_: Exception) {
        ByteArray(0)
    }

    private fun importPack(bytes: ByteArray): Map<String, Any?> = when (val r = PetImporter.import(activity, ByteArrayInputStream(bytes))) {
        is ImportResult.Done -> {
            PetOverlayService.refresh(activity, reloadPack = true)
            pushSnapshot()
            mapOf(
                "ok" to true,
                "id" to r.entry.id,
                "name" to r.entry.name,
                "replaced" to r.replaced,
            )
        }
        is ImportResult.Failed -> mapOf(
            "ok" to false,
            "error" to r.error.javaClass.simpleName,
            "detail" to r.error.detail,
        )
    }

    companion object {
        const val CHANNEL = "deepy/pet"
        private const val TAG = "PetPlugin"
    }
}
