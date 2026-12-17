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
        val game = Game(seed, agents).also { it.recorder = rec }

        collectJob = viewModelScope.launch {
            game.state.collect { s ->
                _state.value = s
                persist(seed, rec, diff, s)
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
        private const val KEY_SAVE = "save_v5"
        private const val KEY_DIFF = "difficulty"
        private fun randomSeed() = Random.nextInt(0, 1_000_000)
    }
}