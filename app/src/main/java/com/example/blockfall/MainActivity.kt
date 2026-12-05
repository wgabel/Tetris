package com.example.blockfall

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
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
    private var held: Runnable? = null
    private var gameOverDialog: AlertDialog? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!running || game.gameOver) return
            handle(game.step())
            if (!game.gameOver) handler.postDelayed(this,game.fallDelayMs)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        setupAudio()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(12),dp(10),dp(12),dp(10))
        }
        val title = TextView(this).apply {
            text = "B L O C K F A L L"; textSize = 21f
            typeface = Typeface.MONOSPACE; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; setPadding(0,dp(8),0,dp(12))
        }
        root.addView(title)
        board = GameView(this,game)
        root.addView(board,LinearLayout.LayoutParams(-1,0,1f))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        addControl(controls,"←\nLEFT", "Move left", true) { game.move(-1) }
        addControl(controls,"→\nRIGHT", "Move right", true) { game.move(1) }
        addControl(controls,"↻\nROTATE", "Rotate clockwise", false) { game.rotate() }
        addControl(controls,"↓\nDOWN", "Move down", true) {
            val event = game.step(manual = true)
            if (running && !game.gameOver) { handler.removeCallbacks(tick); handler.postDelayed(tick,game.fallDelayMs) }
            event
        }
        root.addView(controls,LinearLayout.LayoutParams(-1,dp(82)))
        setContentView(root)
    }
    private fun dp(value:Int) = (value*resources.displayMetrics.density + .5f).toInt()
    private fun addControl(parent:LinearLayout,label:String,description:String,repeat:Boolean,action:()->GameEvent) {
        val button = Button(this).apply {
            text = label; contentDescription = description; isAllCaps = false
            typeface = Typeface.MONOSPACE; textSize = 13f; setTextColor(Color.BLACK)
            backgroundTintList = ColorStateList.valueOf(Color.LTGRAY)
            minWidth = 0; minimumWidth = 0; setPadding(0,0,0,0)
            setOnClickListener { if (running && !game.gameOver) handle(action()) }
        }
        if (repeat) button.setOnTouchListener { v,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopHeld(); v.isPressed = true; v.performClick()
                    if (running && !game.gameOver) {
                        val task = object : Runnable {
                            override fun run() {
                                if (held !== this || !running || game.gameOver) return
                                v.performClick()
                                if (held === this && !game.gameOver) handler.postDelayed(this,75)
                            }
                        }
                        held = task; handler.postDelayed(task,220)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; stopHeld(); true }
                else -> true
            }
        }
        parent.addView(button,LinearLayout.LayoutParams(0,-1,1f).apply { setMargins(dp(2),dp(6),dp(2),0) })
    }
    private fun stopHeld() { held?.let { handler.removeCallbacks(it) }; held = null }
    private fun handle(event:GameEvent) {
        if (event == GameEvent.CLEAR || event == GameEvent.GAME_OVER) {
            board.animateClearedRows(game.clearedRows)
        }
        board.invalidate()
        sounds[event]?.let { audio.play(it,.55f,.55f,1,0,1f) }
        if (event == GameEvent.GAME_OVER) {
            stopHeld(); handler.removeCallbacks(tick); music?.pause()
            gameOverDialog = AlertDialog.Builder(this).setTitle("GAME OVER")
                .setMessage("Score: ${game.score}\nLines: ${game.lines}")
                .setCancelable(false).setPositiveButton("PLAY AGAIN") { _,_ ->
                    game.reset(); board.clearAnimations(); if (running) startGameLoop()
                }.show()
        }
    }
    private fun setupAudio() {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        audio = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build()
        sounds[GameEvent.MOVE] = audio.load(this,R.raw.move,1)
        sounds[GameEvent.ROTATE] = audio.load(this,R.raw.rotate,1)
        sounds[GameEvent.LOCK] = audio.load(this,R.raw.lock,1)
        sounds[GameEvent.CLEAR] = audio.load(this,R.raw.clear,1)
        sounds[GameEvent.GAME_OVER] = audio.load(this,R.raw.gameover,1)
        music = MediaPlayer.create(this,R.raw.music)?.apply { isLooping = true; setVolume(.24f,.24f) }
    }
    private fun startGameLoop() { handler.removeCallbacks(tick); handler.postDelayed(tick,game.fallDelayMs); music?.start() }
    override fun onResume() { super.onResume(); running = true; audio.autoResume(); if (!game.gameOver) startGameLoop() }
    override fun onPause() { running = false; stopHeld(); handler.removeCallbacks(tick); music?.pause(); audio.autoPause(); super.onPause() }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); gameOverDialog?.dismiss(); music?.release(); audio.release(); super.onDestroy() }
}
