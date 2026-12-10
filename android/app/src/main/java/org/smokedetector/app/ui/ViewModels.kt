package org.smokedetector.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.screens.DashboardModel
import org.smokedetector.screens.DeviceZone
import org.smokedetector.screens.DuelsModel
import org.smokedetector.screens.FeedModel
import org.smokedetector.screens.ForgotPasswordModel
import org.smokedetector.screens.FriendsModel
import org.smokedetector.screens.Language
import org.smokedetector.screens.LeaguesModel
import org.smokedetector.screens.LoginModel
import org.smokedetector.screens.Me
import org.smokedetector.screens.OnboardingModel
import org.smokedetector.screens.ProgressModel
import org.smokedetector.screens.RegisterModel
import org.smokedetector.screens.SettingsModel
import java.time.ZoneId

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
 *
 * [model] is `null` when no account with a plan is loaded in the instant the screen is made (a logout or an ended
 * session racing the screen: [org.smokedetector.screens.AppModel.dashboard] refuses then). The screen shows "Loading…"
 * and the change of the route that follows takes over; nothing throws.
 */
class DashboardViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: DashboardModel? = madeForAccount { app.appModel.dashboard(viewModelScope, app.triggers, app.lastProduct) }?.also { it.start() }

    override fun onCleared() {
        model?.close()
    }
}

/** The friends screen ([org.smokedetector.screens.Route.Friends]); `null` as for [DashboardViewModel]. */
class FriendsViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: FriendsModel? = madeForAccount { app.appModel.friends(viewModelScope) }?.also { it.start() }

    override fun onCleared() {
        model?.close()
    }
}

/** The duels screen ([org.smokedetector.screens.Route.Duels]); `null` as for [DashboardViewModel]. */
class DuelsViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: DuelsModel? = madeForAccount { app.appModel.duels(viewModelScope) }?.also { it.start() }

    override fun onCleared() {
        model?.close()
    }
}

/** The leagues screen ([org.smokedetector.screens.Route.Leagues]); `null` as for [DashboardViewModel]. */
class LeaguesViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: LeaguesModel? = madeForAccount { app.appModel.leagues(viewModelScope) }?.also { it.start() }

    override fun onCleared() {
        model?.close()
    }
}

/** The feed ([org.smokedetector.screens.Route.Feed]); `null` as for [DashboardViewModel]. */
class FeedViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: FeedModel? = madeForAccount { app.appModel.feed(viewModelScope) }?.also { it.start() }

    override fun onCleared() {
        model?.close()
    }
}

/**
 * The progress ([org.smokedetector.screens.Route.Progress]); `null` as for [DashboardViewModel]. The badges shown are
 * the process's per-account store; the clock is the device's (only for "awarded in the last 14 days").
 */
class ProgressViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: ProgressModel? = madeForAccount { app.appModel.progress(viewModelScope, app.shownBadges) }?.also { it.start() }

    override fun onCleared() {
        model?.close()
    }
}

/**
 * The settings ([org.smokedetector.screens.Route.Settings]); `null` as for [DashboardViewModel]. The device's zone is
 * read when the profile offers it (it may change while the app runs).
 */
class SettingsViewModel(app: SmokeDetectorApp) : ViewModel() {
    val model: SettingsModel? = madeForAccount {
        app.appModel.settings(viewModelScope, DeviceZone { ZoneId.systemDefault().id })
    }?.also { it.start() }

    override fun onCleared() {
        model?.close()
    }
}

/**
 * A screen model of the signed-in area, or `null` when the app model refuses to make one because no account with a plan
 * is loaded in that instant (its documented `IllegalStateException`). Anything else is a bug and is not caught.
 */
internal inline fun <T> madeForAccount(make: () -> T): T? = try {
    make()
} catch (_: IllegalStateException) {
    null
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
