package com.sanguo.card.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sanguo.card.ai.Ai
import com.sanguo.card.core.Action
import com.sanguo.card.core.Agent
import com.sanguo.card.core.Difficulty
import com.sanguo.card.core.Game
import com.sanguo.card.core.GameState
import com.sanguo.card.core.HumanAgent
import com.sanguo.card.core.HumanPrompt
import com.sanguo.card.core.ReplayingAgent
import com.sanguo.card.core.RecordedStep
import com.sanguo.card.core.SaveCodec
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** 本地战绩：总对局数与主公（玩家）获胜局数 */
data class GameStats(val total: Int = 0, val wins: Int = 0) {
    val winRate: Int get() = if (total == 0) 0 else (wins * 100.0 / total).toInt()
}

class GameViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("sanguo", Context.MODE_PRIVATE)
    val sound = SoundFx(app)

    private val human = HumanAgent()
    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state
    val prompt: StateFlow<HumanPrompt?> = human.prompt

    /** 是否停在首页 */
    private val _atStart = MutableStateFlow(true)
    val atStart: StateFlow<Boolean> = _atStart

    private val _hasSave = MutableStateFlow(prefs.getString(KEY_SAVE, null) != null)
    val hasSave: StateFlow<Boolean> = _hasSave

    private val _difficulty = MutableStateFlow(loadDifficulty())
    val difficulty: StateFlow<Difficulty> = _difficulty

    private val _soundOn = MutableStateFlow(prefs.getBoolean(KEY_SOUND, true))
    val soundOn: StateFlow<Boolean> = _soundOn

    private val _musicOn = MutableStateFlow(prefs.getBoolean(KEY_MUSIC, true))
    val musicOn: StateFlow<Boolean> = _musicOn

    private val _stats = MutableStateFlow(GameStats(prefs.getInt(KEY_TOTAL, 0), prefs.getInt(KEY_WINS, 0)))
    val stats: StateFlow<GameStats> = _stats

    /** 首局新手提示是否还需要展示 */
    private val _guideNeeded = MutableStateFlow(!prefs.getBoolean(KEY_GUIDE, false))
    val guideNeeded: StateFlow<Boolean> = _guideNeeded

    private var resultRecorded = false

    init {
        sound.enabled = _soundOn.value
        sound.musicEnabled = _musicOn.value
        sound.resume()
    }

    fun setSound(on: Boolean) {
        _soundOn.value = on
        sound.enabled = on
        prefs.edit().putBoolean(KEY_SOUND, on).apply()
    }

    fun setMusic(on: Boolean) {
        _musicOn.value = on
        sound.musicEnabled = on
        prefs.edit().putBoolean(KEY_MUSIC, on).apply()
    }

    fun dismissGuide() {
        _guideNeeded.value = false
        prefs.edit().putBoolean(KEY_GUIDE, true).apply()
    }

    fun resetStats() {
        _stats.value = GameStats()
        prefs.edit().remove(KEY_TOTAL).remove(KEY_WINS).apply()
    }

    private fun recordResult(state: GameState) {
        if (resultRecorded || !state.finished || state.winner == null) return
        resultRecorded = true
        val old = _stats.value
        val next = GameStats(old.total + 1, old.wins + if (state.winner == "lord") 1 else 0)
        _stats.value = next
        prefs.edit().putInt(KEY_TOTAL, next.total).putInt(KEY_WINS, next.wins).apply()
    }

    private var gameJob: Job? = null
    private var collectJob: Job? = null
    private var recorder: MutableList<RecordedStep>? = null

    private fun loadDifficulty(): Difficulty =
        runCatching { Difficulty.valueOf(prefs.getString(KEY_DIFF, null) ?: "") }.getOrDefault(Difficulty.NORMAL)

    fun setDifficulty(d: Difficulty) {
        _difficulty.value = d
        prefs.edit().putString(KEY_DIFF, d.name).apply()
    }

    fun newGame() = launchGame(randomSeed(), emptyList(), _difficulty.value)

    fun continueGame() {
        val saved = prefs.getString(KEY_SAVE, null) ?: return
        val (seed, diffName, steps) = SaveCodec.decode(saved) ?: return
        val diff = runCatching { Difficulty.valueOf(diffName) }.getOrDefault(Difficulty.NORMAL)
        _difficulty.value = diff
        launchGame(seed, steps, diff)
    }

    fun showStart() {
        _atStart.value = true
    }

    private fun launchGame(seed: Int, steps: List<RecordedStep>, diff: Difficulty) {
        gameJob?.cancel()
        collectJob?.cancel()
        human.cancelPending()

        val cursor = AtomicInteger(0)
        val live = listOf<Agent>(human, Ai(420, diff), Ai(420, diff), Ai(420, diff), Ai(420, diff))
        val agents = live.mapIndexed { i, a -> ReplayingAgent(i, steps, cursor, a) }

        val rec = mutableListOf<RecordedStep>().apply { addAll(steps) }
        recorder = rec
        resultRecorded = false
        val game = Game(seed, agents).also { it.recorder = rec }

        collectJob = viewModelScope.launch {
            game.state.collect { s ->
                _state.value = s
                persist(seed, rec, diff, s)
                recordResult(s)
            }
        }
        _atStart.value = false
        game.setup()
        gameJob = viewModelScope.launch { game.start() }
    }

    private fun persist(seed: Int, rec: MutableList<RecordedStep>, diff: Difficulty, s: GameState) {
        if (s.finished) {
            if (prefs.contains(KEY_SAVE)) {
                prefs.edit().remove(KEY_SAVE).apply()
                _hasSave.value = false
            }
            return
        }
        prefs.edit().putString(KEY_SAVE, SaveCodec.encode(seed, rec, diff.name)).apply()
        if (!_hasSave.value) _hasSave.value = true
    }

    fun submit(action: Action) = human.submit(action)

    override fun onCleared() {
        gameJob?.cancel()
        collectJob?.cancel()
        human.cancelPending()
        sound.release()
    }

    companion object {
        private const val KEY_SAVE = "save_v6"
        private const val KEY_DIFF = "difficulty"
        private const val KEY_SOUND = "sound_on"
        private const val KEY_MUSIC = "music_on"
        private const val KEY_TOTAL = "stat_total"
        private const val KEY_WINS = "stat_wins"
        private const val KEY_GUIDE = "guide_seen"
        private fun randomSeed() = Random.nextInt(0, 1_000_000)
    }
}