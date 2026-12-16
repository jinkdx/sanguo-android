package com.sanguo.card.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.sanguo.card.R

/** 轻量音效：SoundPool 预加载 6 个合成短音，按引擎事件触发 */
class SoundFx(context: Context) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val ids = mapOf(
        "card" to pool.load(context, R.raw.fx_card, 1),
        "attack" to pool.load(context, R.raw.fx_card, 1),
        "damage" to pool.load(context, R.raw.fx_hit, 1),
        "heal" to pool.load(context, R.raw.fx_heal, 1),
        "judge" to pool.load(context, R.raw.fx_judge, 1),
        "win" to pool.load(context, R.raw.fx_win, 1),
        "lose" to pool.load(context, R.raw.fx_lose, 1),
    )

    fun play(kind: String) {
        val id = ids[kind] ?: return
        pool.play(id, 0.9f, 0.9f, 1, 0, 1f)
    }

    fun release() = pool.release()
}