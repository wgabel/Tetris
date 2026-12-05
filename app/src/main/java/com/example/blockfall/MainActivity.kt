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
import android.widget.CheckBox
import android.widget.RadioGroup
import android.widget.RadioButton
import android.widget.ScrollView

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
    private enum class Screen { MENU, PLAYING, PAUSED }
    private var screen = Screen.MENU
    private var pauseDialog: AlertDialog? = null
    private var hasSession = false
    private var highScore = 0
    private var musicEnabled = true
    private var soundEnabled = true
    private var repeatSpeed = 1
    private var lastSave = 0L
    private val repeatDelays = longArrayOf(230,160,100)
    private val repeatIntervals = longArrayOf(110,75,45)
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
            if (running && !game.gameOver) {
                if (now-lastSave >= 5000) saveSession()
                handler.postDelayed(this,16)
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK
        haptics = prefs.getBoolean("haptics",true)
        musicEnabled = prefs.getBoolean("music",true)
        soundEnabled = prefs.getBoolean("sound",true)
        repeatSpeed = prefs.getInt("repeatSpeed",1).coerceIn(0,2)
        highScore = prefs.getInt("highScore",0).coerceAtLeast(0)
        hasSession = prefs.getString("session",null)?.let { GameSave.decode(it) }?.let { game.restore(it) } == true
        if (!hasSession) prefs.edit().remove("session").apply()
        setupAudio()
        showMenu()
    }
    private fun screenRoot() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.rgb(24,24,24))
        setPadding(dp(10),dp(4),dp(10),dp(8))
    }
    private fun showMenu() {
        stopLoop()
        screen = Screen.MENU
        val root = screenRoot().apply { gravity = Gravity.CENTER }
        fun label(value: String, size: Float, color: Int = Color.WHITE) {
            root.addView(TextView(this).apply {
                text = value; textSize = size; setTextColor(color)
                typeface = Typeface.create(Typeface.MONOSPACE,Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0,dp(8),0,dp(8))
            },LinearLayout.LayoutParams(-1,-2))
        }
        fun menuButton(value: String, action: () -> Unit) {
            val button = Button(this).apply {
                text = value; textSize = 17f; styleButton(this)
                setOnClickListener { action() }
            }
            root.addView(button,LinearLayout.LayoutParams(-1,dp(60)).apply {
                setMargins(dp(24),dp(5),dp(24),dp(5))
            })
        }
        label("■ ■ ■",30f)
        label("BLOCKFALL",32f)
        label("CLASSIC BLOCK PUZZLE",12f,Color.LTGRAY)
        label("BEST  " + highScore.toString(),20f)
        if (hasSession) menuButton("CONTINUE") { openGame() }
        menuButton("NEW GAME") {
            if (hasSession) AlertDialog.Builder(this).setTitle("Start a new game?")
                .setMessage("Your current saved game will be replaced.")
                .setNegativeButton("CANCEL",null)
                .setPositiveButton("NEW GAME") { _,_ -> newGame() }.show()
            else newGame()
        }
        menuButton("SETTINGS") { showSettings() }
        setContentView(root)
    }
    private fun newGame() {
        game.reset(); hasSession=true; saveSession(); openGame()
    }
    private fun openGame() {
        screen=Screen.PLAYING
        buildGameScreen()
        if (resumed) startLoop()
    }
    private fun buildGameScreen() {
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
        val pause = Button(this).apply {
            text = "Ⅱ"; textSize = 23f; contentDescription = "Pause game"; styleButton(this)
            setOnClickListener { showPause() }
        }
        header.addView(pause,LinearLayout.LayoutParams(dp(48),dp(46)).apply { rightMargin=dp(4) })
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
                                if (held[button] === this && !game.gameOver) handler.postDelayed(this,repeatIntervals[repeatSpeed])
                            }
                        }
                        held[button] = task; handler.postDelayed(task,repeatDelays[repeatSpeed])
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
        if (soundEnabled && sound != null && !(automatic && event == GameEvent.MOVE)) {
            val pitch = if (event == GameEvent.CLEAR) 1f + .12f*((lock?.rows?.size ?: 1)-1) else 1f
            audio.play(sound,.55f,.55f,1,0,pitch)
        }
        if (lock != null || event == GameEvent.HOLD || event == GameEvent.GAME_OVER) saveSession()
        if (event == GameEvent.GAME_OVER) {
            stopLoop()
            screen=Screen.PAUSED
            gameOverDialog = AlertDialog.Builder(this).setTitle("GAME OVER")
                .setMessage("Score: ${game.score}\nLines: ${game.lines}")
                .setCancelable(false).setPositiveButton("PLAY AGAIN") { _,_ -> newGame() }
                .setNegativeButton("MAIN MENU") { _,_ -> showMenu() }.show()
        }
    }
    private fun saveSession() {
        highScore=maxOf(highScore,game.score)
        val snapshot=game.snapshot()
        hasSession=snapshot!=null
        prefs.edit().putInt("highScore",highScore).apply {
            if (snapshot==null) remove("session") else putString("session",GameSave.encode(snapshot))
        }.apply()
        lastSave=SystemClock.uptimeMillis()
    }
    private fun showPause() {
        if (screen==Screen.MENU || game.gameOver || pauseDialog!=null || settingsOpen || !resumed) return
        screen=Screen.PAUSED
        stopLoop(); saveSession()
        pauseDialog=AlertDialog.Builder(this).setTitle("PAUSED")
            .setMessage("Score: ${game.score}    Best: $highScore")
            .setCancelable(false)
            .setPositiveButton("RESUME") { _,_ -> screen=Screen.PLAYING; if (resumed) startLoop() }
            .setNegativeButton("MAIN MENU") { _,_ -> showMenu() }
            .create().apply {
                setOnDismissListener { pauseDialog=null }
                show()
            }
    }
    private fun showSettings() {
        if (settingsOpen) return
        settingsOpen=true
        stopLoop()
        if (screen!=Screen.MENU && !game.gameOver) saveSession()
        val contents=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(4),dp(20),dp(8))
        }
        fun check(label: String, enabled: Boolean): CheckBox = CheckBox(this).apply {
            text=label; isChecked=enabled
            contents.addView(this)
        }
        val musicCheck=check("Music",musicEnabled)
        val soundCheck=check("Sound effects",soundEnabled)
        val shakeCheck=check("Screen shake",prefs.getBoolean("shake",true))
        val hapticCheck=check("Haptic feedback",haptics)
        contents.addView(TextView(this).apply { text="Held-button repeat speed"; setPadding(0,dp(12),0,0) })
        val speed=RadioGroup(this).apply {
            orientation=RadioGroup.VERTICAL
            listOf("Relaxed","Normal","Fast").forEachIndexed { i,name ->
                addView(RadioButton(this@MainActivity).apply { id=100+i; text=name })
            }
            check(100+repeatSpeed)
        }
        contents.addView(speed)
        val scroll=ScrollView(this).apply { addView(contents) }
        settingsDialog=AlertDialog.Builder(this).setTitle("SETTINGS").setView(scroll)
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("SAVE") { _,_ ->
                musicEnabled=musicCheck.isChecked; soundEnabled=soundCheck.isChecked
                haptics=hapticCheck.isChecked; repeatSpeed=(speed.checkedRadioButtonId-100).coerceIn(0,2)
                if (::board.isInitialized) board.shakeEnabled=shakeCheck.isChecked
                prefs.edit().putBoolean("music",musicEnabled).putBoolean("sound",soundEnabled)
                    .putBoolean("shake",shakeCheck.isChecked).putBoolean("haptics",haptics)
                    .putInt("repeatSpeed",repeatSpeed).apply()
            }.create().apply {
                setOnDismissListener {
                    settingsOpen=false; settingsDialog=null
                    if (resumed && !isFinishing && !isDestroyed && !game.gameOver) {
                        if (screen==Screen.PLAYING) startLoop()
                        else if (screen==Screen.PAUSED) showPause()
                    }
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
        handler.removeCallbacks(tick); handler.postDelayed(tick,16); if (musicEnabled) music?.start()
    }
    private fun stopLoop() {
        running=false; stopAllHeld(); handler.removeCallbacks(tick); music?.pause()
    }
    override fun onResume() {
        super.onResume(); resumed=true; audio.autoResume()
        if (!settingsOpen && !game.gameOver && screen==Screen.PAUSED) showPause()
        else if (!settingsOpen && !game.gameOver && screen==Screen.PLAYING) startLoop()
    }
    override fun onPause() {
        resumed=false
        if (screen==Screen.PLAYING && !game.gameOver) { screen=Screen.PAUSED; saveSession() }
        stopLoop(); audio.autoPause(); super.onPause()
    }
    @Deprecated("Legacy back handling for the native Activity")
    override fun onBackPressed() {
        if (screen==Screen.MENU) super.onBackPressed() else showPause()
    }
    override fun onDestroy() {
        resumed=false; stopLoop(); handler.removeCallbacksAndMessages(null)
        settingsDialog?.dismiss(); pauseDialog?.dismiss(); gameOverDialog?.dismiss()
        music?.release(); audio.release(); super.onDestroy()
    }
}
