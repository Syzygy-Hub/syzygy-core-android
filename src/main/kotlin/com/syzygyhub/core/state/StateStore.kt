package com.syzygyhub.core.state

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update

/**
 * Reduces the current state with an action to produce a new state.
 *
 * @param S the state type.
 * @param A the action type.
 */
fun interface StateReducer<S, A> {
    /** Returns a new state by applying [action] to [state]. */
    fun reduce(
        state: S,
        action: A,
    ): S
}

/**
 * A reactive store that holds immutable state, dispatches actions through a reducer,
 * and exposes the state as a [StateFlow]. It is safe to use from multiple threads.
 *
 * @param initialState the initial state value.
 * @param reducer the pure function that computes the next state. Under contention it can
 *   run more than once for one action.
 */
class StateStore<S, A>(
    initialState: S,
    private val reducer: StateReducer<S, A>,
) {
    private val mutableState = MutableStateFlow(initialState)
    private val disposed = MutableStateFlow(false)

    /** The current state as a [StateFlow]. */
    val state: StateFlow<S> = mutableState.asStateFlow()

    /**
     * Dispatches an [action] through the reducer, updating the state atomically.
     * Does nothing once the store is disposed.
     */
    fun dispatch(action: A) {
        mutableState.update { current -> if (disposed.value) current else reducer.reduce(current, action) }
    }

    /**
     * Creates a derived [Flow] by applying [selector] to each state, emitting only when the
     * selected value changes. It completes after [dispose], having emitted the final value.
     *
     * @param selector a function that extracts a sub-value from the state.
     */
    fun <T> select(selector: (S) -> T): Flow<T> =
        combine(mutableState, disposed) { current, done -> current to done }
            .transformWhile { (current, done) ->
                // The state cannot change after disposal, so read it directly to get the final one.
                emit(if (done) mutableState.value else current)
                !done
            }.map { selector(it) }
            .distinctUntilChanged()

    /**
     * Stops the store: later actions are ignored and [select] flows complete. [state] keeps
     * the final value.
     */
    fun dispose() {
        disposed.value = true
    }
}
