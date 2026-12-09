package com.example.mirchiradio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Station artwork as a carousel: the selected station in the middle, its neighbours
 * smaller, dimmed and blurred at the sides (blur needs Android 12+). The row follows
 * the finger; on release it settles on the nearest station. Tapping a side logo
 * moves to it. [onSwipe] gets +1 (next) or -1 (previous) once a move has finished.
 */
class Carousel(
    context: Context,
    private val slideSize: Int,
    private val count: Int,
    private val logo: (Int) -> Bitmap?,
) : FrameLayout(context) {

    var onSwipe: (Int) -> Unit = {}

    /** The station in the middle. */
    var index = 0
        private set

    private val density = resources.displayMetrics.density
    private val slides = SLOTS.map { slot ->
        ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, 18 * density)
            }
            clipToOutline = true
            elevation = 10 * density
            importantForAccessibility = if (slot == 0) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
            this@Carousel.addView(this, LayoutParams(slideSize, slideSize, Gravity.CENTER))
        }
    }
    private val step get() = slideSize * STEP

    init {
        clipChildren = true
        contentDescription = "Station artwork. Swipe left or right to change station."
        layout(0f)
    }

    /** Shows station [i] in the middle; [centerArt] (e.g. song cover) replaces its logo. */
    fun show(i: Int, centerArt: Bitmap? = null) {
        index = i
        SLOTS.forEachIndexed { n, slot ->
            slides[n].setImageBitmap(if (slot == 0 && centerArt != null) centerArt else logo(wrap(i + slot)))
        }
        layout(0f)
    }

    /** Animates to the neighbour in [direction], then reports it. */
    fun slideTo(direction: Int) {
        if (animator?.isRunning == true) return
        animateTo(-direction.toFloat()) {
            show(wrap(index + direction))
            onSwipe(direction)
        }
    }

    private fun wrap(i: Int) = ((i % count) + count) % count

    /** [offset]: how far the row has moved, in slides (-1 = next station centred). */
    private fun layout(offset: Float) {
        current = offset
        SLOTS.forEachIndexed { n, slot ->
            val look = look(slot + offset)
            slides[n].apply {
                translationX = (slot + offset) * step
                scaleX = look.scale; scaleY = look.scale
                alpha = look.alpha
                translationZ = -look.away * 6 * density   // the middle one on top
                if (Build.VERSION.SDK_INT >= 31) {
                    val r = look.blur * density
                    setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
                }
            }
        }
    }

    private var current = 0f
    private var animator: ValueAnimator? = null
    private fun animateTo(target: Float, then: () -> Unit = {}) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(current, target).apply {
            duration = 260
            interpolator = DecelerateInterpolator()
            addUpdateListener { layout(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) { if (!cancelled) then() }
            })
            start()
        }
    }

    // ---- Touch -------------------------------------------------------------------

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var horizontal: Boolean? = null
    private var velocity: VelocityTracker? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (animator?.isRunning == true) return false
                downX = e.x; downY = e.y; horizontal = null
                velocity = VelocityTracker.obtain().also { it.addMovement(e) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                val dx = e.x - downX
                val dy = e.y - downY
                if (horizontal == null && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    horizontal = abs(dx) > abs(dy)
                    // Horizontal: keep the gesture (don't let the page scroll take it).
                    if (horizontal == true) parent.requestDisallowInterceptTouchEvent(true)
                }
                if (horizontal == true) layout((dx / step).coerceIn(-1f, 1f))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = e.x - downX
                velocity?.apply { addMovement(e); computeCurrentVelocity(1000) }
                val vx = (velocity?.xVelocity ?: 0f) / density   // dp per second
                velocity?.recycle(); velocity = null
                val up = e.actionMasked == MotionEvent.ACTION_UP
                when {
                    horizontal == true && up -> {
                        val dir = decide(dx / step, vx)
                        if (dir != 0) slideTo(dir) else animateTo(0f)
                    }
                    horizontal == true -> animateTo(0f)
                    up -> {
                        val side = tapSide(e.x - width / 2f, slideSize / 2f)
                        if (side != 0) slideTo(side) else performClick()
                    }
                }
                horizontal = null
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    /** How a slide looks at [pos] slides from the middle. */
    data class Look(val away: Float, val scale: Float, val alpha: Float, val blur: Float)

    companion object {
        /** Two neighbours each side, so a new one is already there as the row moves. */
        val SLOTS = listOf(-2, -1, 0, 1, 2)
        /** Distance between slide centres, as a fraction of the slide size. */
        const val STEP = 0.78f

        fun look(pos: Float): Look {
            val away = min(abs(pos), 1f)
            return Look(
                away = away,
                scale = 1f - 0.28f * away,
                alpha = max(0f, 1f - 0.45f * away - max(0f, abs(pos) - 1f)),
                blur = 4f * away,
            )
        }

        /**
         * Where a released drag goes: +1 next, -1 previous, 0 back. [moved] is the drag
         * in slides (negative = left), [vx] the finger speed in dp per second.
         */
        fun decide(moved: Float, vx: Float): Int = when {
            abs(moved) > 1f / 3 -> if (moved < 0) 1 else -1
            abs(vx) > 500 && abs(moved) > 0.08f && (vx < 0) == (moved < 0) -> if (moved < 0) 1 else -1
            else -> 0
        }

        /** A tap [x] from the middle: on a side logo (+1 right, -1 left) or not (0). */
        fun tapSide(x: Float, halfSlide: Float): Int = when {
            x > halfSlide -> 1
            x < -halfSlide -> -1
            else -> 0
        }
    }
}
