package org.jellyfin.mobile.player.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * Container for the floating mini-player overlay that passes single taps through to child buttons
 * while intercepting swipes, drags, and multi-finger pinches anywhere on the surface.
 */
@Suppress("ClickableViewAccessibility")
class MiniPlayerTouchLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var lastInterceptDownTime = Long.MIN_VALUE

    var touchHandler: ((MotionEvent) -> Boolean)? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val handler = touchHandler ?: return super.onInterceptTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastInterceptDownTime = ev.downTime
                handler.invoke(ev)
                return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount >= 2) {
                    handler.invoke(ev)
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount >= 2 || hypot(ev.x - downX, ev.y - downY) >= touchSlop) {
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                handler.invoke(cancel)
                cancel.recycle()
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.downTime == lastInterceptDownTime) {
            return true
        }
        return touchHandler?.invoke(event) ?: super.onTouchEvent(event)
    }
}
