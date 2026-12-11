package com.astrlocal.ai.core.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 无障碍桥：把系统的节点树与手势能力交给 [Automation]。
 * Manifest 与 res/xml/accessibility_service_config.xml 已声明，这里只管生命周期与转发。
 */
class AstrAccessService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        Automation.attach(this)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Automation.detach(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Automation.detach(this)
        super.onDestroy()
    }

    override fun onInterrupt() {
        // 系统要求实现，无需处理
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 只记包名给 dump 做上下文，重活都由 Automation 按需在操作时做
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty()) Automation.noteEventPackage(pkg)
    }

    /** 当前活动窗口的根节点，调用方用完负责回收。 */
    fun rootNode(): AccessibilityNodeInfo? = try {
        rootInActiveWindow
    } catch (t: Throwable) {
        null
    }

    /** 返回键/主页/最近任务等全局动作。 */
    fun performGlobal(action: Int): Boolean = try {
        performGlobalAction(action)
    } catch (t: Throwable) {
        false
    }

    /** 派发手势，回调在主线程；返回值只表示是否成功提交。 */
    fun dispatch(g: GestureDescription, cb: ((Boolean) -> Unit)? = null): Boolean = try {
        dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                cb?.invoke(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                cb?.invoke(false)
            }
        }, null)
    } catch (t: Throwable) {
        false
    }
}
