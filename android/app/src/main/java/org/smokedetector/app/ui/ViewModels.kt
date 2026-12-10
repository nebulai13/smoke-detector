package org.smokedetector.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.screens.DashboardModel
import org.smokedetector.screens.ForgotPasswordModel
import org.smokedetector.screens.Language
import org.smokedetector.screens.LoginModel
import org.smokedetector.screens.Me
import org.smokedetector.screens.OnboardingModel
import org.smokedetector.screens.RegisterModel

// One Android ViewModel per screen model: it owns the model on `viewModelScope`, so the model (and what was typed)
// survives a rotation, and the model's work ends when the screen is left. The AppModel is not here: it lives in the
// Application, as long as the process.

class LoginViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model = LoginModel(app.services, app.appModel, viewModelScope)
}

class RegisterViewModel(app: SmokeDetectorApp, language: Language, timeZone: String) : ViewModel() {
    val model = RegisterModel(app.services, app.appModel, viewModelScope, language, timeZone).also { it.load() }
}

class ForgotPasswordViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model = ForgotPasswordModel(app.services, app.appModel, viewModelScope)
}

class OnboardingViewModel(app: SmokeDetectorApp, me: Me) : ViewModel() {
    val model = OnboardingModel(app.services, me, app.appModel, viewModelScope)
}

/**
 * The dashboard of the account loaded ([org.smokedetector.screens.Route.Home]): made by the app model on
 * `viewModelScope`, started once, and closed when the screen goes (nothing is sent or asked after that). It runs the
 * core's auto sync itself, on the process's triggers.
 */
class DashboardViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: DashboardModel = app.appModel.dashboard(viewModelScope, app.triggers, app.lastProduct).also { it.start() }

    override fun onCleared() {
        model.close()
    }
}

/**
 * The ViewModels of the screen shown, in a store of their own that is cleared when another screen is shown: a login
 * screen opened again after a logout starts empty (no password of before stays in memory), and the work of a screen
 * that was left ends. Kept across a rotation, because this holder is itself a ViewModel of the activity.
 */
class ScreenStores : ViewModel() {
    private var shown: String? = null
    private var store = ViewModelStore()

    /** The owner for the screen [key]; a new, empty one when the screen changed since the last call. */
    fun ownerFor(key: String): ViewModelStoreOwner {
        if (key != shown) {
            store.clear()
            store = ViewModelStore()
            shown = key
        }
        val current = store
        return object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = current
        }
    }

    override fun onCleared() {
        store.clear()
    }
}
