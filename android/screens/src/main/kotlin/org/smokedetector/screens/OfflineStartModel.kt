package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.Logbook
import org.smokedetector.core.logging.ProductType

/**
 * The offline start's state. Nothing of the account is in it: no name, no count of the day, no number of logs that
 * waited before, not the product it logged last.
 *
 * @property product the product of the next log: the first of the contract until the user chooses another; the choice
 *   is remembered nowhere.
 * @property logged how many logs this visit made and did not undo.
 * @property status [PluralKey.OfflineLogged] with [logged], `null` while it is 0 (a live status in the UI).
 * @property canUndo "Undo" is shown: there is a log of this visit to take back.
 * @property message a log that could not be kept ([StringKey.ProblemUnexpected]).
 */
public data class OfflineStartState(
    val products: List<ProductType> = ProductType.entries,
    val product: ProductType = ProductType.Cigarette,
    val logged: Int = 0,
    val status: Text? = null,
    val canUndo: Boolean = false,
    val message: Text? = null,
) {
    /** Without the count of this visit (NFR-06). */
    override fun toString(): String = "OfflineStartState(product=$product, status=$status, canUndo=$canUndo, message=$message)"
}

/**
 * Starting without a connection (FR-LOG-02, NFR-03; HLD §6.2, decided by the owner on 2026-12-08 in exactly this
 * narrow form; the web's `OfflineStartScreen.tsx`). Made by [AppModel] for the account last signed in on this device,
 * whose id it never shows.
 *
 * [log] puts a log of [OfflineStartState.product] into that account's logbook (`Logbook.log`); nothing is sent from
 * here: the account's own app sends it once the server has confirmed the session for the same account. [undo] takes
 * back the last log of this visit (`Logbook.remove`), never one from before. One change of the logbook at a time.
 * "Try again" is [AppModel.tryAgain]. The words are in the device's language.
 */
public class OfflineStartModel internal constructor(
    private val scope: CoroutineScope,
    private val logbook: suspend () -> Logbook,
) {
    private val _state = MutableStateFlow(OfflineStartState())

    // The ids of the logs of this visit, newest last: what "Undo" may take back. Changed only while [changing] is held.
    private val ofThisVisit = ArrayList<String>()
    private val changing = Mutex()

    public val state: StateFlow<OfflineStartState> = _state.asStateFlow()

    public fun chooseProduct(product: ProductType) {
        _state.update { it.copy(product = product) }
    }

    public fun log(): Job = scope.launch {
        changing.withLock {
            val product = _state.value.product
            val made = request({ failed() }) { logbook().log(LogInput(product)) } ?: return@withLock
            ofThisVisit += made.id
            counted()
        }
    }

    public fun undo(): Job = scope.launch {
        changing.withLock {
            // Never a log from before this visit.
            val last = ofThisVisit.lastOrNull() ?: return@withLock
            request({ failed() }) { logbook().remove(last) } ?: return@withLock
            ofThisVisit.removeAt(ofThisVisit.lastIndex)
            counted()
        }
    }

    private fun counted() {
        val logged = ofThisVisit.size
        _state.update {
            it.copy(
                logged = logged,
                status = if (logged == 0) null else Text.Plural(PluralKey.OfflineLogged, logged),
                canUndo = logged > 0,
                message = null,
            )
        }
    }

    private fun failed() {
        _state.update { it.copy(message = words(StringKey.ProblemUnexpected)) }
    }
}
