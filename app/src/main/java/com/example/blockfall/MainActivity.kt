package com.example.blockfall

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioAttributes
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
import android.widget.ProgressBar

class MainActivity : Activity() {
    private val game = Game()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var board: GameView
    private lateinit var audio: SoundPool
    private val sounds = mutableMapOf<GameEvent,Int>()
    private lateinit var music: BackgroundMusic
    private var running = false
    private var lastTick = 0L
    private var cascadeWasPlaying=false
    private fun playCascadeSounds(now: Long) {
        val waves=board.advanceCascade(now)
        if (!soundEnabled) return
        val sound=sounds[GameEvent.CLEAR] ?: return
        for (wave in waves) audio.play(sound,.55f,.55f,1,0,(1f+.15f*(wave-1)).coerceAtMost(2f))
    }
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
    private var specialButton: Button? = null
    private var energyBar: ProgressBar? = null
    private var specialDialog: AlertDialog? = null
    private val specialSounds = mutableMapOf<Shape,Int>()
    private fun bestKey(mode: GameMode) = if (mode == GameMode.CLASSIC) "highScore" else "arcadeBest"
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
            val wasSettling = board.isSettling(now)
            playCascadeSounds(now)
            if (!wasSettling && !cascadeWasPlaying) dispatch(automatic = true) { game.advance(delta) }
            val settlingNow=board.isSettling()
            if (cascadeWasPlaying != settlingNow) updateSpecialButton()
            cascadeWasPlaying=settlingNow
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
        hasSession = prefs.getString("session",null)?.let { GameSave.decode(it) }?.let { game.restore(it) } == true
        highScore = prefs.getInt(bestKey(game.mode),0).coerceAtLeast(0)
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
        label("CLASSIC / ARCADE",12f,Color.LTGRAY)
        label("CLASSIC BEST  "+prefs.getInt(bestKey(GameMode.CLASSIC),0),16f)
        label("ARCADE BEST   "+prefs.getInt(bestKey(GameMode.ARCADE),0),16f)
        if (hasSession) menuButton("CONTINUE "+game.mode.name) { openGame() }
        menuButton("CLASSIC") { confirmNew(GameMode.CLASSIC) }
        menuButton("ARCADE") { confirmNew(GameMode.ARCADE) }
        menuButton("SETTINGS") { showSettings() }
        setContentView(root)
        syncMusic()
    }
    private fun confirmNew(mode: GameMode) {
        if (hasSession) AlertDialog.Builder(this).setTitle("Start "+mode.name.lowercase()+"?")
            .setMessage("Your current saved game will be replaced.")
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("NEW GAME") { _,_ -> newGame(mode) }.show()
        else newGame(mode)
    }
    private fun newGame(mode: GameMode = game.mode) {
        game.reset(mode); highScore=prefs.getInt(bestKey(mode),0)
        hasSession=true; saveSession(); openGame()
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
            text = if (game.mode==GameMode.ARCADE) "ARCADE" else "BLOCKFALL"; textSize = 23f; typeface = Typeface.create(Typeface.MONOSPACE,Typeface.BOLD)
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
        specialButton=null; energyBar=null
        if (game.mode==GameMode.ARCADE) {
            energyBar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                max=Game.ENERGY_COST
                progressTintList=ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList=ColorStateList.valueOf(Color.DKGRAY)
            }
            root.addView(energyBar,LinearLayout.LayoutParams(-1,dp(7)).apply { setMargins(dp(2),dp(2),dp(2),0) })
            specialButton=Button(this).apply {
                styleButton(this); textSize=13f
                setOnClickListener { if (running && !board.isSettling() && game.specialReady) showSpecialChoice() }
            }
            root.addView(specialButton,LinearLayout.LayoutParams(-1,dp(49)).apply { setMargins(dp(2),dp(3),dp(2),0) })
            updateSpecialButton()
        }
        setContentView(root)
    }
    private fun updateSpecialButton() {
        energyBar?.progress=game.energy.coerceAtMost(Game.ENERGY_COST)
        specialButton?.apply {
            isEnabled=game.specialReady && !board.isSettling()
            alpha=if (isEnabled) 1f else .65f
            text=when {
                game.pendingSpecial!=null -> "NEXT SPECIAL: "+game.pendingSpecial!!.name
                game.specialReady -> "CHOOSE SPECIAL  •  "+game.energy+"/"+Game.ENERGY_COST
                else -> "SPECIAL ENERGY  "+game.energy+"/"+Game.ENERGY_COST
            }
        }
    }
    private fun showSpecialChoice() {
        if (!game.specialReady || specialDialog!=null || settingsOpen) return
        stopLoop()
        val choices=game.specialChoices
        specialDialog=AlertDialog.Builder(this).setTitle("CHOOSE SPECIAL")
            .setItems(choices.map { it.name+" — "+it.description }.toTypedArray()) { _,index ->
                if (game.chooseSpecial(choices[index])) {
                    saveSession(); updateSpecialButton(); board.invalidate()
                }
            }.setNegativeButton("CANCEL",null).create().apply {
                setOnDismissListener {
                    specialDialog=null
                    if (resumed && screen==Screen.PLAYING && !game.gameOver) startLoop()
                    else if (resumed && screen==Screen.PAUSED) showPause()
                }
                show()
            }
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
                    if (!running || game.gameOver || board.isSettling()) return@setOnTouchListener true
                    stopHeld(button); v.isPressed = true; v.performClick()
                    if (running && !game.gameOver && !board.isSettling()) {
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
        if (board.isSettling()) return
        val old = game.active
        val oldId = game.pieceId
        val event = action()
        val lock = game.lastLock
        if (event == GameEvent.NONE && lock == null) return
        board.updatePiece(oldId,old)
        updateSpecialButton()
        if (lock != null) {
            board.animateLock(lock)
            cascadeWasPlaying=board.isSettling()
            if (cascadeWasPlaying) stopAllHeld()
            updateSpecialButton()
            if (haptics) board.performHapticFeedback(if (lock.rows.isNotEmpty() || lock.dropDistance>0)
                HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
        }
        val sound = if (event != GameEvent.GAME_OVER && lock != null && lock.piece.shape.special)
            specialSounds[lock.piece.shape] ?: sounds[event] else sounds[event]
        if (soundEnabled && sound != null && !(automatic && event == GameEvent.MOVE)) {
            val pitch = if (event == GameEvent.CLEAR) 1f + .12f*((lock?.rows?.size ?: 1).coerceIn(1,4)-1) else 1f
            audio.play(sound,.55f,.55f,1,0,pitch)
        }
        if (lock != null || event == GameEvent.HOLD || event == GameEvent.GAME_OVER) saveSession()
        if (event == GameEvent.GAME_OVER) {
            stopLoop()
            screen=Screen.PAUSED
            finishGameOver()
        }
    }
    private fun finishGameOver() {
        if (!resumed || !game.gameOver || screen!=Screen.PAUSED || gameOverDialog?.isShowing==true) return
        val now=SystemClock.uptimeMillis()
        playCascadeSounds(now)
        if (board.isSettling(now)) {
            handler.postDelayed({ finishGameOver() },38L)
            return
        }
        gameOverDialog = AlertDialog.Builder(this).setTitle("GAME OVER")
            .setMessage("Score: ${game.score}\nLines: ${game.lines}")
            .setCancelable(false).setPositiveButton("PLAY AGAIN") { _,_ -> newGame() }
            .setNegativeButton("MAIN MENU") { _,_ -> showMenu() }.show()
    }
    private fun saveSession() {
        highScore=maxOf(highScore,game.score)
        val snapshot=game.snapshot()
        hasSession=snapshot!=null
        prefs.edit().putInt(bestKey(game.mode),highScore).apply {
            if (snapshot==null) remove("session") else putString("session",GameSave.encode(snapshot))
        }.apply()
        lastSave=SystemClock.uptimeMillis()
    }
    private fun showPause() {
        if (screen==Screen.MENU || game.gameOver || pauseDialog!=null || specialDialog!=null || settingsOpen || !resumed) return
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
                    syncMusic()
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
        specialSounds[Shape.BOMB]=audio.load(this,R.raw.bomb,1)
        specialSounds[Shape.DRILL]=audio.load(this,R.raw.drill,1)
        specialSounds[Shape.LIGHTNING]=audio.load(this,R.raw.lightning,1)
        specialSounds[Shape.GRAVITY]=audio.load(this,R.raw.gravity,1)
        specialSounds[Shape.SINGLE]=audio.load(this,R.raw.single,1)
        specialSounds[Shape.MULTIPLIER]=audio.load(this,R.raw.multiplier,1)
        music = BackgroundMusic(this,attributes)
    }
    private fun syncMusic() {
        if (::music.isInitialized) music.setPlaying(resumed && musicEnabled && !settingsOpen && specialDialog==null &&
            (screen==Screen.MENU || (screen==Screen.PLAYING && running && !game.gameOver)))
    }
    private fun startLoop() {
        running=true; lastTick=SystemClock.uptimeMillis()
        cascadeWasPlaying=board.isSettling(lastTick)
        handler.removeCallbacks(tick); handler.postDelayed(tick,16); syncMusic()
    }
    private fun stopLoop() {
        running=false; stopAllHeld(); handler.removeCallbacks(tick); if (::music.isInitialized) music.setPlaying(false)
    }
    override fun onResume() {
        super.onResume(); resumed=true; audio.autoResume()
        if (game.gameOver && screen==Screen.PAUSED) finishGameOver()
        if (!settingsOpen && specialDialog==null && !game.gameOver && screen==Screen.PAUSED) showPause()
        else if (!settingsOpen && specialDialog==null && !game.gameOver && screen==Screen.PLAYING) startLoop()
        syncMusic()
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
        specialDialog?.dismiss(); settingsDialog?.dismiss(); pauseDialog?.dismiss(); gameOverDialog?.dismiss()
        music.release(); audio.release(); super.onDestroy()
    }
}
