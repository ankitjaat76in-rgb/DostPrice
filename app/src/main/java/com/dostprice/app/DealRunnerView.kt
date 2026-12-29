package com.dostprice.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Lightweight Chrome Dino-style tap-to-jump mini-game ("Deal Runner")
 * rendered with pure Android Canvas & Paint — zero external image assets.
 * Runs in OLED Dark Mode while the 5 parallel hidden WebViews fetch live prices.
 */
class DealRunnerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface ScoreListener {
        fun onNewBestScore(bestScore: Int)
        fun onUserInteracted()
    }

    var scoreListener: ScoreListener? = null
    private var bestScore: Int = 0
    private var score: Int = 0
    private var hasUserTapped: Boolean = false

    private val density = context.resources.displayMetrics.density
    private val sp = context.resources.displayMetrics.scaledDensity

    // Paints — OLED Dark Mode Palette matching Dost Price
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0D1117") }
    private val groundLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#30363D")
        strokeWidth = 2f * density
    }
    private val groundFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#161B22") }
    private val runnerBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1F6FEB") }
    private val runnerTrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        strokeWidth = 2.2f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E6EDF3") }
    private val obstaclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DA3633") }
    private val obstacleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 9.5f * sp
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val coinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#238636") }
    private val coinBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#56D364")
        strokeWidth = 1.5f * density
        style = Paint.Style.STROKE
    }
    private val coinTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * sp
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6EDF3")
        textSize = 11f * sp
        textAlign = Paint.Align.RIGHT
        isFakeBoldText = true
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8B949E")
        textSize = 10.5f * sp
        textAlign = Paint.Align.LEFT
    }
    private val overlayBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC0D1117") }
    private val gameOverTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F85149")
        textSize = 15f * sp
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val gameOverSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6EDF3")
        textSize = 11.5f * sp
        textAlign = Paint.Align.CENTER
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#30363D")
        strokeWidth = 1.5f * density
    }

    private data class Obstacle(var x: Float, val w: Float, val h: Float)
    private data class Coin(var x: Float, val yOffset: Float, val r: Float, var collected: Boolean = false)

    private val obstacles = mutableListOf<Obstacle>()
    private val coins = mutableListOf<Coin>()
    private val cartPath = Path()
    private val tempRect = RectF()

    // Physics state
    private var groundY = 0f
    private var runnerX = 0f
    private var runnerY = 0f // distance above ground (0 = on ground)
    private var runnerVelY = 0f
    private var isJumping = false
    private var isGameOver = false
    private var isPaused = false
    private var speedPxPerSec = 0f
    private var spawnTimer = 0f
    private var coinTimer = 0f
    private var groundScroll = 0f
    private var lastFrameNanos = 0L

    private val gravity = 1450f * density
    private val jumpVelocity = 520f * density
    private val baseSpeed = 205f * density
    private val runnerW = 34f * density
    private val runnerH = 26f * density

    private val loopRunnable = object : Runnable {
        override fun run() {
            if (isPaused || !isAttachedToWindow) return
            val now = System.nanoTime()
            if (lastFrameNanos == 0L) lastFrameNanos = now
            val dt = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrameNanos = now
            update(dt)
            invalidate()
            postOnAnimation(this)
        }
    }

    fun setBestScore(best: Int) {
        bestScore = max(bestScore, best)
        invalidate()
    }

    fun hasInteracted(): Boolean = hasUserTapped

    fun startOrResume() {
        if (!isPaused && lastFrameNanos != 0L) return
        isPaused = false
        lastFrameNanos = 0L
        removeCallbacks(loopRunnable)
        postOnAnimation(loopRunnable)
    }

    fun pauseGame() {
        isPaused = true
        lastFrameNanos = 0L
        removeCallbacks(loopRunnable)
    }

    fun resetGame() {
        score = 0
        isGameOver = false
        runnerY = 0f
        runnerVelY = 0f
        isJumping = false
        speedPxPerSec = baseSpeed
        spawnTimer = 0.9f
        coinTimer = 0.55f
        obstacles.clear()
        coins.clear()
        lastFrameNanos = 0L
        if (!isPaused) {
            removeCallbacks(loopRunnable)
            postOnAnimation(loopRunnable)
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        groundY = h - 24f * density
        runnerX = 34f * density
        if (speedPxPerSec == 0f) speedPxPerSec = baseSpeed
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!isPaused) {
            lastFrameNanos = 0L
            postOnAnimation(loopRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        pauseGame()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            hasUserTapped = true
            scoreListener?.onUserInteracted()
            if (isGameOver) {
                resetGame()
            } else {
                triggerJump()
            }
            parent?.requestDisallowInterceptTouchEvent(true)
            performClick()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    private fun triggerJump() {
        if (!isJumping) {
            isJumping = true
            runnerVelY = jumpVelocity
        }
    }

    private fun update(dt: Float) {
        if (width == 0 || height == 0 || isGameOver) return

        // Ramp speed smoothly as score climbs
        speedPxPerSec = min(baseSpeed * 1.95f, baseSpeed + (score * 0.25f * density))
        groundScroll = (groundScroll + speedPxPerSec * dt) % (28f * density)

        // Runner vertical jump physics
        if (isJumping) {
            runnerY += runnerVelY * dt
            runnerVelY -= gravity * dt
            if (runnerY <= 0f) {
                runnerY = 0f
                runnerVelY = 0f
                isJumping = false
            }
        }

        // Passive distance score
        score += max(0, (dt * 12f).toInt())
        if (score > bestScore) {
            bestScore = score
            scoreListener?.onNewBestScore(bestScore)
        }

        // Spawn red "MRP" obstacles
        spawnTimer -= dt
        if (spawnTimer <= 0f) {
            val h = Random.nextFloat().let { 22f * density + it * 14f * density }
            val w = 28f * density
            obstacles.add(Obstacle(x = width + 16f * density, w = w, h = h))
            spawnTimer = 1.15f + Random.nextFloat() * 0.9f
        }

        // Spawn green collectible "₹" coins
        coinTimer -= dt
        if (coinTimer <= 0f) {
            val floatHeight = (24f + Random.nextFloat() * 44f) * density
            coins.add(Coin(x = width + 22f * density, yOffset = floatHeight, r = 10.5f * density))
            coinTimer = 1.4f + Random.nextFloat() * 1.1f
        }

        // Move & check collisions
        val rLeft = runnerX + 4f * density
        val rRight = runnerX + runnerW - 4f * density
        val rBottom = groundY - runnerY
        val rTop = rBottom - runnerH + 3f * density

        val obsIter = obstacles.iterator()
        while (obsIter.hasNext()) {
            val o = obsIter.next()
            o.x -= speedPxPerSec * dt
            if (o.x + o.w < -10f) {
                obsIter.remove()
                continue
            }
            val oLeft = o.x + 2f * density
            val oRight = o.x + o.w - 2f * density
            val oTop = groundY - o.h + 2f * density
            if (rRight > oLeft && rLeft < oRight && rBottom > oTop) {
                isGameOver = true
                if (score > bestScore) {
                    bestScore = score
                    scoreListener?.onNewBestScore(bestScore)
                }
            }
        }

        val coinIter = coins.iterator()
        while (coinIter.hasNext()) {
            val c = coinIter.next()
            c.x -= speedPxPerSec * dt
            if (c.x + c.r < -10f || c.collected) {
                coinIter.remove()
                continue
            }
            val cy = groundY - c.yOffset
            if (rRight > c.x - c.r && rLeft < c.x + c.r && rBottom > cy - c.r && rTop < cy + c.r) {
                c.collected = true
                score += 25
                if (score > bestScore) {
                    bestScore = score
                    scoreListener?.onNewBestScore(bestScore)
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Background
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Ground strip
        canvas.drawRect(0f, groundY, w, h, groundFillPaint)
        canvas.drawLine(0f, groundY, w, groundY, groundLinePaint)

        // Subtle scrolling dashes on ground
        var dashX = -groundScroll
        val dashY = groundY + 11f * density
        while (dashX < w) {
            canvas.drawLine(dashX, dashY, dashX + 12f * density, dashY, dashPaint)
            dashX += 28f * density
        }

        // Top HUD
        canvas.drawText("Deal Runner", 12f * density, 19f * density, hintPaint)
        canvas.drawText("Score: $score | Best: $bestScore", w - 12f * density, 19f * density, hudPaint)

        // Draw floating green "₹" coins
        coins.forEach { c ->
            if (!c.collected) {
                val cy = groundY - c.yOffset
                canvas.drawCircle(c.x, cy, c.r, coinPaint)
                canvas.drawCircle(c.x, cy, c.r, coinBorderPaint)
                canvas.drawText("\u20B9", c.x, cy + 4f * density, coinTextPaint)
            }
        }

        // Draw red "MRP" obstacles
        obstacles.forEach { o ->
            tempRect.set(o.x, groundY - o.h, o.x + o.w, groundY)
            canvas.drawRoundRect(tempRect, 5f * density, 5f * density, obstaclePaint)
            canvas.drawText("MRP", o.x + o.w / 2f, groundY - o.h / 2f + 3.5f * density, obstacleTextPaint)
        }

        // Draw cute geometric shopping cart runner
        drawShoppingCartRunner(canvas)

        // Tap hint before first jump
        if (!hasUserTapped && !isGameOver) {
            canvas.drawText("Tap to Jump!", w / 2f, groundY / 2f - 6f * density, gameOverSubPaint)
        }

        // Game Over overlay
        if (isGameOver) {
            canvas.drawRect(0f, 0f, w, h, overlayBgPaint)
            canvas.drawText("Game Over!", w / 2f, h / 2f - 6f * density, gameOverTitlePaint)
            canvas.drawText("Score: $score  •  Tap to Restart", w / 2f, h / 2f + 16f * density, gameOverSubPaint)
        }
    }

    private fun drawShoppingCartRunner(canvas: Canvas) {
        val left = runnerX
        val bottom = groundY - runnerY
        val wheelR = 4.2f * density
        val bodyBottom = bottom - wheelR * 1.6f
        val bodyTop = bottom - runnerH

        // Cart basket trapezoid
        cartPath.reset()
        cartPath.moveTo(left + 5f * density, bodyTop + 4f * density)
        cartPath.lineTo(left + runnerW - 2f * density, bodyTop + 4f * density)
        cartPath.lineTo(left + runnerW - 6f * density, bodyBottom)
        cartPath.lineTo(left + 9f * density, bodyBottom)
        cartPath.close()
        canvas.drawPath(cartPath, runnerBodyPaint)
        canvas.drawPath(cartPath, runnerTrimPaint)

        // Handle
        canvas.drawLine(
            left + 1f * density,
            bodyTop,
            left + 5f * density,
            bodyTop + 4f * density,
            runnerTrimPaint
        )

        // Small white smile/speed bar inside basket
        val midY = (bodyTop + 4f * density + bodyBottom) / 2f
        canvas.drawLine(left + 12f * density, midY, left + runnerW - 9f * density, midY, runnerTrimPaint)

        // Wheels
        canvas.drawCircle(left + 12f * density, bottom - wheelR, wheelR, wheelPaint)
        canvas.drawCircle(left + runnerW - 9f * density, bottom - wheelR, wheelR, wheelPaint)
    }
}
