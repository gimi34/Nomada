package io.github.gimi34.nomada.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Pausar dentro de un rato. El servicio lo vigila; la pantalla lo pone y enseña lo que falta. */
object SleepTimer {
    private val _endAt = MutableStateFlow(0L)  // hora (ms) a la que se pausa; 0: apagado
    val endAt: StateFlow<Long> = _endAt

    fun start(minutes: Int) { _endAt.value = System.currentTimeMillis() + minutes * 60_000L }
    fun cancel() { _endAt.value = 0L }
}
