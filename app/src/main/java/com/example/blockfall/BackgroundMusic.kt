package com.example.blockfall

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import android.widget.Toast

/** Main-looper player with explicit preparation, lifecycle intent, and a PCM fallback. */
internal class BackgroundMusic(context: Context, private val attributes: AudioAttributes) {
    companion object {
        private const val TAG = "BlockfallMusic"
        private const val VOLUME = .65f
    }
    private val app = context.applicationContext
    private val sources = intArrayOf(R.raw.music,R.raw.music_fallback)
    private var player: MediaPlayer? = null
    private var sourceIndex = 0
    private var ready = false
    private var wanted = false
    private var closed = false

    /** Preparation may complete after a pause or settings change; honor current intent. */
    fun setPlaying(play: Boolean) {
        if (closed) return
        val changed = play != wanted
        wanted = play
        val current = player
        if (current == null) {
            if (wanted && changed) open(0)
        } else if (ready) applyIntent(current)
    }

    private fun open(index: Int) {
        if (closed || !wanted) return
        sourceIndex=index
        val current=MediaPlayer()
        player=current
        ready=false
        try {
            current.setAudioAttributes(attributes)
            current.setOnErrorListener { failed,what,extra ->
                fail(failed,"MediaPlayer error what=$what extra=$extra")
                true
            }
            current.setOnPreparedListener { prepared ->
                if (closed || player !== prepared) return@setOnPreparedListener
                try {
                    prepared.isLooping=true
                    prepared.setVolume(VOLUME,VOLUME)
                    ready=true
                    Log.i(TAG,"Prepared source $sourceIndex: ${prepared.duration} ms")
                    applyIntent(prepared)
                } catch (e: Exception) {
                    fail(prepared,"Could not configure prepared music",e)
                }
            }
            val descriptor=app.resources.openRawResourceFd(sources[index])
                ?: error("Music resource has no file descriptor")
            descriptor.use { current.setDataSource(it.fileDescriptor,it.startOffset,it.length) }
            current.prepareAsync()
        } catch (e: Exception) {
            fail(current,"Could not prepare music source $index",e)
        }
    }

    private fun applyIntent(current: MediaPlayer) {
        if (closed || player !== current || !ready) return
        try {
            if (wanted && !current.isPlaying) {
                current.start()
                Log.i(TAG,"Started music source $sourceIndex")
            } else if (!wanted && current.isPlaying) {
                current.pause()
            }
        } catch (e: Exception) {
            fail(current,"Could not change music playback state",e)
        }
    }

    private fun fail(failed: MediaPlayer,message: String,cause: Throwable? = null) {
        if (closed || player !== failed) return
        Log.e(TAG,message,cause)
        val next=sourceIndex+1
        disposePlayer()
        if (!wanted) return
        if (next<sources.size) open(next)
        else Toast.makeText(app,"Music playback failed. Sound effects are still available.",Toast.LENGTH_LONG).show()
    }

    private fun disposePlayer() {
        val old=player
        player=null; ready=false
        old?.release()
    }

    fun release() {
        if (closed) return
        closed=true; wanted=false
        disposePlayer()
    }
}
