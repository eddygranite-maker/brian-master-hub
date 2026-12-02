package com.example.aibutlerbrian.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.example.aibutlerbrian.voice.VoiceCommandActivity
import java.lang.ref.WeakReference
import java.util.Locale

class BrianAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var homeCommand: HomeCommand? = null
    private var scheduled = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = WeakReference(this)
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (homeCommand != null &&
            event?.packageName?.toString() == GOOGLE_HOME_PACKAGE
        ) schedule(350)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (instance?.get() === this) instance = null
        super.onDestroy()
    }

    fun clickVisibleText(text: String): Boolean {
        val nodes = rootInActiveWindow?.findAccessibilityNodeInfosByText(text).orEmpty()
        return nodes.any { clickable(it)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    private fun startHomeCommand(device: String, turnOn: Boolean): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(GOOGLE_HOME_PACKAGE)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) }
            ?: return false
        homeCommand = HomeCommand(device, turnOn, 0)
        startActivity(intent)
        schedule(1200)
        return true
    }

    private fun schedule(delay: Long) {
        if (scheduled) return
        scheduled = true
        handler.postDelayed({
            scheduled = false
            processHomeCommand()
        }, delay)
    }

    private fun processHomeCommand() {
        val command = homeCommand ?: return
        val root = rootInActiveWindow ?: return retry(command)
        val deviceNode = findDeviceNode(root, command.device)

        if (deviceNode == null) {
            if (scroll(root)) retry(command, 700) else retry(command)
            return
        }

        val card = clickable(deviceNode)
        if (card == null) {
            retry(command)
            return
        }

        val words = allText(card)
            .split(" ")
            .filter { it.isNotBlank() }
            .toSet()
        val currentState = when {
            "off" in words || "offline" in words -> false
            "on" in words -> true
            else -> null
        }

        if (currentState == command.turnOn) {
            complete(command, true)
        } else if (card.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            complete(command, false)
        } else {
            retry(command)
        }
    }

    private fun findDeviceNode(
        root: AccessibilityNodeInfo,
        device: String,
    ): AccessibilityNodeInfo? {
        val target = normalise(device)
        val searchResults = root.findAccessibilityNodeInfosByText(device).orEmpty()
        searchResults.firstOrNull { node ->
            val label = normalise(node.text, node.contentDescription)
            label == target || label.contains(target)
        }?.let { return it }

        return find(root) { node ->
            val label = normalise(node.text, node.contentDescription)
            label == target || label.contains(target)
        }
    }

    private fun allText(node: AccessibilityNodeInfo): String {
        val parts = mutableListOf<String>()
        fun collect(current: AccessibilityNodeInfo) {
            listOfNotNull(current.text, current.contentDescription)
                .forEach { parts.add(it.toString()) }
            for (index in 0 until current.childCount) {
                current.getChild(index)?.let(::collect)
            }
        }
        collect(node)
        return normalise(parts.joinToString(" "))
    }

    private fun retry(command: HomeCommand, delay: Long = 500) {
        val attempts = command.attempts + 1
        if (attempts >= 12) {
            homeCommand = null
            toast("I opened Google Home, but could not find the control for ${command.device}.")
        } else {
            homeCommand = command.copy(attempts = attempts)
            schedule(delay)
        }
    }

    private fun complete(command: HomeCommand, alreadySet: Boolean) {
        homeCommand = null
        val state = if (command.turnOn) "on" else "off"
        toast(
            if (alreadySet) "${command.device} is already $state."
            else "${command.device} turned $state."
        )
    }

    private fun find(
        node: AccessibilityNodeInfo,
        matches: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (matches(node)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            find(child, matches)?.let { return it }
        }
        return null
    }

    private fun scroll(node: AccessibilityNodeInfo): Boolean {
        if (node.isScrollable &&
            node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        ) return true
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (scroll(child)) return true
        }
        return false
    }

    private fun clickable(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var node: AccessibilityNodeInfo? = start
        while (node != null && !node.isClickable) node = node.parent
        return node
    }

    private fun normalise(vararg values: CharSequence?): String = values
        .filterNotNull()
        .joinToString(" ")
        .lowercase(Locale.UK)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

    private fun toast(message: String) {
        handler.post { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }

    private data class HomeCommand(
        val device: String,
        val turnOn: Boolean,
        val attempts: Int,
    )

    companion object {
        private const val GOOGLE_HOME_PACKAGE = "com.google.android.apps.chromecast.app"

        @Volatile
        private var instance: WeakReference<BrianAccessibilityService>? = null

        fun openBrianVoiceCommand(): Boolean {
            val service = instance?.get() ?: return false
            return try {
                service.startActivity(
                    Intent(service, VoiceCommandActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                )
                true
            } catch (_: Exception) {
                false
            }
        }

        fun controlGoogleHome(
            context: Context,
            device: String,
            turnOn: Boolean,
        ): HomeControlLaunchResult {
            val service = instance?.get()
            if (service == null) {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return HomeControlLaunchResult.ACCESSIBILITY_DISABLED
            }
            return if (service.startHomeCommand(device, turnOn)) {
                HomeControlLaunchResult.STARTED
            } else {
                HomeControlLaunchResult.GOOGLE_HOME_NOT_INSTALLED
            }
        }
    }
}

enum class HomeControlLaunchResult {
    STARTED,
    ACCESSIBILITY_DISABLED,
    GOOGLE_HOME_NOT_INSTALLED,
}
