package org.readera.openreadera

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryNavigationDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun awaitLabel(label: String, click: Boolean = false) {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (!node.refresh()) return null
            if (node.text?.toString() == label || node.contentDescription?.toString() == label) {
                if (node.isVisibleToUser) return node
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { child -> find(child)?.let { return it } }
            }
            return null
        }
        val end = SystemClock.uptimeMillis() + 10000
        while (SystemClock.uptimeMillis() < end) {
            val roots = instrumentation.uiAutomation.windows.mapNotNull { it.root } + listOfNotNull(instrumentation.uiAutomation.rootInActiveWindow)
            for (root in roots.filter { it.packageName?.toString() == instrumentation.targetContext.packageName }) {
                val node = find(root)
                if (node != null) {
                    if (click) {
                        val rect = android.graphics.Rect()
                        node.getBoundsInScreen(rect)
                        val now = SystemClock.uptimeMillis()
                        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                            val event = android.view.MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, rect.exactCenterX(), rect.exactCenterY(), 0)
                            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                            try { check(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
                        }
                        SystemClock.sleep(400)
                    }
                    return
                }
            }
            SystemClock.sleep(120)
        }
        val root = instrumentation.uiAutomation.rootInActiveWindow
        error("No se encontró $label, paquete ${root?.packageName}, nodos ${root?.childCount}")
    }

    @Test fun destinationsAndLibraryTabsCanBeReached() {
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitLabel("Autores", true)
            awaitLabel("Todos", true)
            awaitLabel("Notas", true)
            awaitLabel("Citas y notas")
            awaitLabel("Inicio", true)
            awaitLabel("Favoritos")
            awaitLabel("Biblioteca", true)
            awaitLabel("Todos")
        }
    }
}
