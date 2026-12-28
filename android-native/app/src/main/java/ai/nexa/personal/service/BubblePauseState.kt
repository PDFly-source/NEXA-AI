package ai.nexa.personal.service

/** Pure pause-state rules, separated so service lifecycle behavior is unit-testable. */
internal object BubblePauseState {
    fun initial(persisted: Boolean): Boolean = persisted
    fun next(current: Boolean): Boolean = !current
    fun allowsMicrophoneAction(paused: Boolean): Boolean = !paused
}
