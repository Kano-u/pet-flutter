package com.deepy.pet_flutter

import android.content.Intent
import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

/** Single-screen host for the Flutter settings UI, plus the pet plugin's lifecycle hooks. */
class MainActivity : FlutterActivity() {
    private var plugin: PetPlugin? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        plugin?.handleScrollExtra(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        plugin?.handleScrollExtra(intent)
    }

    override fun onStart() {
        super.onStart()
        plugin?.onActivityStarted()
    }

    override fun onResume() {
        super.onResume()
        plugin?.onActivityResumed()
    }

    override fun onStop() {
        super.onStop()
        // A configuration change recreates this page; keep the overlay hidden across it.
        plugin?.onActivityStopped()
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val p = PetPlugin(this)
        p.attach(flutterEngine.dartExecutor.binaryMessenger)
        plugin = p
        flutterEngine.plugins.add(DynamicColorPlugin())
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        plugin?.detach()
        plugin = null
        super.cleanUpFlutterEngine(flutterEngine)
    }

    companion object {
        const val EXTRA_SCROLL_TO = "scroll_to"
    }
}
