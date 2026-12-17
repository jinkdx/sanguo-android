package com.sanguo.card.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.sanguo.card.R

/** 轻量音效：SoundPool 预加载短音（按引擎事件 / 点牌触发），MediaPlayer 循环播放背景音乐；两项都可开关 */
class SoundFx(context: Context) {
    private val appContext = context.applicationContext

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val ids = mapOf(
        "card" to pool.load(appContext, R.raw.fx_card, 1),
        "attack" to pool.load(appContext, R.raw.fx_card, 1),
        "damage" to pool.load(appContext, R.raw.fx_hit, 1),
        "heal" to pool.load(appContext, R.raw.fx_heal, 1),
        "judge" to pool.load(appContext, R.raw.fx_judge, 1),
        "win" to pool.load(appContext, R.raw.fx_win, 1),
        "lose" to pool.load(appContext, R.raw.fx_lose, 1),
        "click" to pool.load(appContext, R.raw.fx_click, 1),
    )

    var enabled: Boolean = true
    var musicEnabled: Boolean = true
        set(value) {
            field = value
            if (value) startMusic() else stopMusic()
        }

    private var bgm: MediaPlayer? = null
    private var released = false

    private fun startMusic() {
        if (released || bgm != null) return
        // 单元测试（Robolectric）环境下 MediaPlayer 可能不可用，失败时静默跳过
        runCatching {
            val mp = MediaPlayer.create(appContext, R.raw.bgm) ?: return
            mp.isLooping = true
            mp.setVolume(0.22f, 0.22f)
            mp.start()
            bgm = mp
        }
    }

    private fun stopMusic() {
        val mp = bgm ?: return
        bgm = null
        runCatching {
            if (mp.isPlaying) mp.stop()
            mp.release()
        }
    }

    fun play(kind: String) {
        if (!enabled || released) return
        val id = ids[kind] ?: return
        pool.play(id, 0.9f, 0.9f, 1, 0, 1f)
    }

    /** 应用启动时按保存的开关恢复背景音乐 */
    fun resume() {
        if (musicEnabled) startMusic()
    }

    fun release() {
        released = true
        stopMusic()
        pool.release()
    }
}