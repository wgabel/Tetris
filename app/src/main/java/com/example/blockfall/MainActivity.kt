package com.example.blockfall

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private val game = Game()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var board: GameView
    private lateinit var audio: SoundPool
    private val sounds = mutableMapOf<GameEvent,Int>()
    private var music: MediaPlayer? = null
    private var running = false
    private var lastTick = 0L
    private val held = mutableMapOf<Button,Runnable>()
    private var gameOverDialog: AlertDialog? = null
    private var settingsDialog: AlertDialog? = null
    private var haptics = true
    private var settingsOpen = false
    private var resumed = false
    private val prefs by lazy { getSharedPreferences("feedback", MODE_PRIVATE) }

    private val tick = object : Runnable {
        override fun run() {
            if (!running || game.gameOver) return
            val now = SystemClock.uptimeMillis()
            val delta = (now-lastTick).coerceIn(0L,100L)
            lastTick = now
            val wasGrounded = game.grounded
            dispatch(automatic = true) { game.advance(delta) }
            if (wasGrounded || game.grounded) board.invalidate()
            if (running && !game.gameOver) handler.postDelayed(this,16)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK
        haptics = prefs.getBoolean("haptics",true)
        setupAudio()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(24,24,24))
            setPadding(dp(10),dp(4),dp(10),dp(8))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "BLOCKFALL"; textSize = 23f; typeface = Typeface.create(Typeface.MONOSPACE,Typeface.BOLD)
            setTextColor(Color.WHITE); letterSpacing = .12f
        }
        header.addView(title,LinearLayout.LayoutParams(0,dp(48),1f).apply { gravity = Gravity.CENTER_VERTICAL })
        title.gravity = Gravity.CENTER_VERTICAL
        val settings = Button(this).apply {
            text = "⚙"; textSize = 23f; contentDescription = "Feedback settings"
            styleButton(this)
            setOnClickListener { showSettings() }
        }
        header.addView(settings,LinearLayout.LayoutParams(dp(48),dp(46)))
        root.addView(header)
        board = GameView(this,game)
        board.shakeEnabled = prefs.getBoolean("shake",true)
        root.addView(board,LinearLayout.LayoutParams(-1,0,1f).apply { topMargin=dp(4); bottomMargin=dp(8) })
        val upper = LinearLayout(this)
        addControl(upper,"←  LEFT","Move left",true) { game.move(-1) }
        addControl(upper,"↻  ROTATE","Rotate clockwise",false) { game.rotate() }
        addControl(upper,"RIGHT  →","Move right",true) { game.move(1) }
        root.addView(upper,LinearLayout.LayoutParams(-1,dp(61)))
        val lower = LinearLayout(this)
        addControl(lower,"HOLD","Hold piece",false) { game.hold() }
        addControl(lower,"↓  DOWN","Soft drop",true) { game.step(manual=true) }
        addControl(lower,"⇊  DROP","Hard drop",false) { game.hardDrop() }
        root.addView(lower,LinearLayout.LayoutParams(-1,dp(61)))
        setContentView(root)
    }
    private fun dp(value:Int) = (value*resources.displayMetrics.density + .5f).toInt()
    private fun styleButton(button: Button) {
        button.apply {
            isAllCaps = false; typeface = Typeface.create(Typeface.MONOSPACE,Typeface.BOLD)
            setTextColor(Color.BLACK); minWidth = 0; minimumWidth = 0; minHeight = 0
            setPadding(0,0,0,0); gravity = Gravity.CENTER
            backgroundTintList = null
            val shape = GradientDrawable().apply {
                setColor(Color.rgb(234,234,234)); cornerRadius = dp(7).toFloat()
                setStroke(dp(1),Color.rgb(130,130,130))
            }
            background = RippleDrawable(ColorStateList.valueOf(0x44000000),shape,null)
            stateListAnimator = null
        }
    }
    private fun addControl(parent:LinearLayout,label:String,description:String,repeat:Boolean,action:()->GameEvent) {
        val button = Button(this).apply {
            text = label; contentDescription = description; textSize = 14f
            styleButton(this)
            setOnClickListener { if (running && !game.gameOver) dispatch(action = action) }
        }
        if (repeat) button.setOnTouchListener { v,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopHeld(button); v.isPressed = true; v.performClick()
                    if (running && !game.gameOver) {
                        val task = object : Runnable {
                            override fun run() {
                                if (held[button] !== this || !running || game.gameOver) return
                                v.performClick()
                                if (held[button] === this && !game.gameOver) handler.postDelayed(this,75)
                            }
                        }
                        held[button] = task; handler.postDelayed(task,160)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; stopHeld(button); true }
                else -> true
            }
        }
        parent.addView(button,LinearLayout.LayoutParams(0,-1,1f).apply { setMargins(dp(2),dp(3),dp(2),dp(3)) })
    }
    private fun stopHeld(button: Button) { held.remove(button)?.let { handler.removeCallbacks(it) }; button.isPressed=false }
    private fun stopAllHeld() { held.keys.toList().forEach { stopHeld(it) } }
    private fun dispatch(automatic: Boolean = false, action: () -> GameEvent) {
        val old = game.active
        val oldId = game.pieceId
        val event = action()
        val lock = game.lastLock
        if (event == GameEvent.NONE && lock == null) return
        board.updatePiece(oldId,old)
        if (lock != null) {
            board.animateLock(lock)
            if (haptics) board.performHapticFeedback(if (lock.rows.isNotEmpty() || lock.dropDistance>0)
                HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
        }
        val sound = sounds[event]
        if (sound != null && !(automatic && event == GameEvent.MOVE)) {
            val pitch = if (event == GameEvent.CLEAR) 1f + .12f*((lock?.rows?.size ?: 1)-1) else 1f
            audio.play(sound,.55f,.55f,1,0,pitch)
        }
        if (event == GameEvent.GAME_OVER) {
            stopLoop()
            gameOverDialog = AlertDialog.Builder(this).setTitle("GAME OVER")
                .setMessage("Score: ${game.score}\nLines: ${game.lines}")
                .setCancelable(false).setPositiveButton("PLAY AGAIN") { _,_ ->
                    game.reset(); board.clearAnimations(); if (resumed && !settingsOpen) startLoop()
                }.show()
        }
    }
    private fun showSettings() {
        if (settingsOpen) return
        settingsOpen=true; stopLoop()
        val options = booleanArrayOf(board.shakeEnabled,haptics)
        settingsDialog = AlertDialog.Builder(this).setTitle("Feedback")
            .setMultiChoiceItems(arrayOf("Screen shake","Haptic feedback"),options) { _,which,checked -> options[which]=checked }
            .setPositiveButton("DONE") { _,_ -> }.create().apply {
                setOnDismissListener {
                    board.shakeEnabled=options[0]; haptics=options[1]
                    prefs.edit().putBoolean("shake",options[0]).putBoolean("haptics",options[1]).apply()
                    settingsOpen=false
                    if (resumed && !game.gameOver && !isFinishing && !isDestroyed) startLoop()
                }
                show()
            }
    }
    private fun setupAudio() {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        audio = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build()
        sounds[GameEvent.MOVE] = audio.load(this,R.raw.move,1)
        sounds[GameEvent.ROTATE] = audio.load(this,R.raw.rotate,1)
        sounds[GameEvent.HOLD] = sounds.getValue(GameEvent.ROTATE)
        sounds[GameEvent.LOCK] = audio.load(this,R.raw.lock,1)
        sounds[GameEvent.CLEAR] = audio.load(this,R.raw.clear,1)
        sounds[GameEvent.GAME_OVER] = audio.load(this,R.raw.gameover,1)
        music = MediaPlayer.create(this,R.raw.music)?.apply { isLooping = true; setVolume(.24f,.24f) }
    }
    private fun startLoop() {
        running=true; lastTick=SystemClock.uptimeMillis()
        handler.removeCallbacks(tick); handler.postDelayed(tick,16); music?.start()
    }
    private fun stopLoop() {
        running=false; stopAllHeld(); handler.removeCallbacks(tick); music?.pause()
    }
    override fun onResume() { super.onResume(); resumed=true; audio.autoResume(); if (!game.gameOver && !settingsOpen) startLoop() }
    override fun onPause() { resumed=false; stopLoop(); audio.autoPause(); super.onPause() }
    override fun onDestroy() { resumed=false; stopLoop(); handler.removeCallbacksAndMessages(null); settingsDialog?.dismiss(); gameOverDialog?.dismiss(); music?.release(); audio.release(); super.onDestroy() }
}
