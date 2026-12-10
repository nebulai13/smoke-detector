package org.smokedetector.screens

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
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
)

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
public class OfflineStartModel internal constructor() {
    public val state: StateFlow<OfflineStartState>
        get() = TODO("not built yet")

    public fun chooseProduct(product: ProductType): Unit = TODO("not built yet")

    public fun log(): Job = TODO("not built yet")

    public fun undo(): Job = TODO("not built yet")
}
