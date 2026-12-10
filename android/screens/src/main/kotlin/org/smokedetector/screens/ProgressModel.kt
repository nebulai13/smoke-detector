package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services
import java.time.Instant

// Slice 4: the progress screen (SRS FR-GAME-06, FR-GAME-08, FR-GAME-09, LEG-04; HLD §4.10, §6.2 "The progress screen";
// the web's `app/useProgress.ts`, `app/shownBadges.ts`, `screens/ProgressScreen.tsx`, `screens/progress/*`).
// Declarations only: not built yet. The word tables below are the web's `badges.about.*` and `milestones.*`.

/** What a badge is for (`badges.about.<key>`, written from SRS Appendix B). */
public val BadgeKey.about: StringKey
    get() = when (this) {
        BadgeKey.FirstCheckIn -> StringKey.BadgeAboutFirstCheckIn
        BadgeKey.FirstSmokeFreeDay -> StringKey.BadgeAboutFirstSmokeFreeDay
        BadgeKey.CheckInStreak7 -> StringKey.BadgeAboutCheckInStreak7
        BadgeKey.CheckInStreak30 -> StringKey.BadgeAboutCheckInStreak30
        BadgeKey.CheckInStreak100 -> StringKey.BadgeAboutCheckInStreak100
        BadgeKey.CheckInStreak365 -> StringKey.BadgeAboutCheckInStreak365
        BadgeKey.UnderLimitStreak7 -> StringKey.BadgeAboutUnderLimitStreak7
        BadgeKey.UnderLimitStreak30 -> StringKey.BadgeAboutUnderLimitStreak30
        BadgeKey.LimitHalved -> StringKey.BadgeAboutLimitHalved
        BadgeKey.TargetReached -> StringKey.BadgeAboutTargetReached
        BadgeKey.FirstDuelWon -> StringKey.BadgeAboutFirstDuelWon
        BadgeKey.FiveDuelsWon -> StringKey.BadgeAboutFiveDuelsWon
        BadgeKey.LeagueChampionWeek -> StringKey.BadgeAboutLeagueChampionWeek
        BadgeKey.LeagueChampionMonth -> StringKey.BadgeAboutLeagueChampionMonth
        BadgeKey.LeagueChampionQuarter -> StringKey.BadgeAboutLeagueChampionQuarter
        BadgeKey.LeagueChampionHalfYear -> StringKey.BadgeAboutLeagueChampionHalfYear
        BadgeKey.Cheerleader -> StringKey.BadgeAboutCheerleader
    }

/** A milestone in the feed: "12 hours since the last session" (`milestones.name.<key>`). */
public val HealthMilestoneKey.nameWords: StringKey
    get() = when (this) {
        HealthMilestoneKey.HeartRate -> StringKey.MilestoneNameHeartRate
        HealthMilestoneKey.CarbonMonoxide -> StringKey.MilestoneNameCarbonMonoxide
        HealthMilestoneKey.Circulation -> StringKey.MilestoneNameCirculation
        HealthMilestoneKey.Breathing -> StringKey.MilestoneNameBreathing
        HealthMilestoneKey.HeartDiseaseHalved -> StringKey.MilestoneNameHeartDiseaseHalved
        HealthMilestoneKey.Stroke -> StringKey.MilestoneNameStroke
        HealthMilestoneKey.LungCancerHalved -> StringKey.MilestoneNameLungCancerHalved
        HealthMilestoneKey.HeartDiseaseGone -> StringKey.MilestoneNameHeartDiseaseGone
    }

/** The heading of a milestone on the progress screen: "After 20 minutes" (`milestones.after.<key>`). */
public val HealthMilestoneKey.after: StringKey
    get() = when (this) {
        HealthMilestoneKey.HeartRate -> StringKey.MilestoneAfterHeartRate
        HealthMilestoneKey.CarbonMonoxide -> StringKey.MilestoneAfterCarbonMonoxide
        HealthMilestoneKey.Circulation -> StringKey.MilestoneAfterCirculation
        HealthMilestoneKey.Breathing -> StringKey.MilestoneAfterBreathing
        HealthMilestoneKey.HeartDiseaseHalved -> StringKey.MilestoneAfterHeartDiseaseHalved
        HealthMilestoneKey.Stroke -> StringKey.MilestoneAfterStroke
        HealthMilestoneKey.LungCancerHalved -> StringKey.MilestoneAfterLungCancerHalved
        HealthMilestoneKey.HeartDiseaseGone -> StringKey.MilestoneAfterHeartDiseaseGone
    }

/** The summary of SRS Appendix C, nothing more (`milestones.summary.<key>`; LEG-04: never "your" body). */
public val HealthMilestoneKey.summary: StringKey
    get() = when (this) {
        HealthMilestoneKey.HeartRate -> StringKey.MilestoneSummaryHeartRate
        HealthMilestoneKey.CarbonMonoxide -> StringKey.MilestoneSummaryCarbonMonoxide
        HealthMilestoneKey.Circulation -> StringKey.MilestoneSummaryCirculation
        HealthMilestoneKey.Breathing -> StringKey.MilestoneSummaryBreathing
        HealthMilestoneKey.HeartDiseaseHalved -> StringKey.MilestoneSummaryHeartDiseaseHalved
        HealthMilestoneKey.Stroke -> StringKey.MilestoneSummaryStroke
        HealthMilestoneKey.LungCancerHalved -> StringKey.MilestoneSummaryLungCancerHalved
        HealthMilestoneKey.HeartDiseaseGone -> StringKey.MilestoneSummaryHeartDiseaseGone
    }

/**
 * Which badges this device has shown to each account (FR-GAME-06: a badge is celebrated once per device; the web's
 * `shownBadges.ts`, a key per account in `localStorage`). DataStore or SharedPreferences in :app, one entry per
 * account, the keys only. The app's [AccountDeviceData.forget] must forget the account's entry too (a logout leaves
 * nothing about the account's badges on the device), and so must the deletion of the account. A store that cannot be
 * read counts as "nothing shown" (the badges of the last 14 days are celebrated again, which is accepted); one that
 * cannot be written changes nothing on the screen.
 */
public interface ShownBadgesStore {
    /** The badges [userId] was shown on this device. */
    public suspend fun shown(userId: String): Set<BadgeKey>

    /** Adds [badges] to those [userId] was shown on this device. */
    public suspend fun remember(userId: String, badges: Set<BadgeKey>)
}

/**
 * A badge card: every badge of [BadgeKey], in its order, earned or not.
 *
 * @property name [BadgeKey.words]. @property about [BadgeKey.about].
 * @property earned [StringKey.ProgressScreenEarnedOn] with a [DayMonthAndYear] of the day it was awarded IN THE
 *   ACCOUNT'S TIME ZONE ("Earned on 1 December 2026"), or [StringKey.ProgressScreenNotYet]: earned and not yet differ
 *   in words, never by colour alone.
 * @property isEarned whether the user holds it (for the gold edge, which only adds to the words).
 * @property isNew a badge to celebrate: the card carries [StringKey.ProgressScreenNew] ("New").
 */
public data class BadgeView(
    val key: BadgeKey,
    val name: Text,
    val about: Text,
    val earned: Text,
    val isEarned: Boolean,
    val isNew: Boolean,
)

/**
 * The region "Badges" ([StringKey.ProgressScreenBadges]; under its heading, always, [StringKey.ProgressScreenWhenAwarded],
 * the UI's).
 *
 * @property loaded the badges were loaded once. While neither [loaded] nor [loadError]: "Loading".
 * @property loadError the words of the problem, which the UI says after [StringKey.ProgressScreenBadgesFailed], with
 *   "Try again" ([ProgressModel.retryBadges]) that loads this region alone.
 * @property badges all 17, in the order of [BadgeKey]; a badge the server sends that this version does not know is
 *   left out and not counted.
 * @property count [StringKey.ProgressScreenEarnedCount] ("2 of 17 earned"), `null` until loaded.
 * @property celebration a status named [StringKey.ProgressScreenNewBadgeLabel] ("New badge") with one line
 *   [StringKey.ProgressScreenNewBadge] ("New badge: First check-in") per new badge, in [BadgeKey] order; empty when there
 *   is none. A badge is new when this device has not shown it to this account ([ShownBadgesStore]) and it was awarded
 *   in the last 14 days by the device's clock (the one place the app reads the device's clock: a device that has shown
 *   nothing yet must not celebrate badges of years ago). Words and a quiet gold edge; no sound, no animation.
 * @property working "Try again" is on its way.
 */
public data class BadgesState(
    val loaded: Boolean = false,
    val loadError: Text? = null,
    val badges: List<BadgeView> = emptyList(),
    val count: Text? = null,
    val celebration: List<Text> = emptyList(),
    val working: Boolean = false,
)

/**
 * A health milestone of the user (all eight of [HealthMilestoneKey], in its order; one this version does not know is
 * left out).
 *
 * @property heading [HealthMilestoneKey.after] ("After 20 minutes"). @property summary [HealthMilestoneKey.summary].
 * @property reached the server's `reached`: the app works out no milestone and reads no clock for it.
 * @property line [StringKey.ProgressScreenReached] ("Time reached"), or [StringKey.ProgressScreenDue] with a
 *   [DayMonthAndYear] of `reachedAt` in the account's time zone ("This time is reached on 15 December 2026, if no
 *   session is logged before then.").
 */
public data class MilestoneView(
    val key: HealthMilestoneKey,
    val heading: Text,
    val summary: Text,
    val reached: Boolean,
    val line: Text,
)

/**
 * The region "Health milestones" ([StringKey.ProgressScreenHealth]). The disclaimer
 * ([StringKey.ProgressScreenDisclaimer], first) and the sources ([StringKey.ProgressScreenSources], last) are the UI's
 * and always there: while loading, after a failure, with and without milestones (LEG-04). After the disclaimer: [since],
 * then the lead ([StringKey.ProgressScreenLead]), then [vapingNote], then [milestones]. No button but "Try again"; no
 * milestone is celebrated or sent anywhere from this screen.
 *
 * @property since [StringKey.ProgressScreenSince] with a [DayMonthAndYear] and the time `HH:mm` (a 24-hour clock in both
 *   languages, as a plain [String]) of the server's `since` in the account's time zone ("Counted from 1 December 2026,
 *   08:00."); `null` without one.
 * @property nothingYet [StringKey.ProgressScreenNothingYet] when `since` is null (then there are no milestones and no
 *   lead).
 * @property vapingNote [StringKey.ProgressScreenVaping] with `vapingOnly`, `null` otherwise (nothing about vaping is said
 *   to somebody who smokes).
 */
public data class HealthState(
    val loaded: Boolean = false,
    val loadError: Text? = null,
    val since: Text? = null,
    val nothingYet: Text? = null,
    val vapingNote: Text? = null,
    val milestones: List<MilestoneView> = emptyList(),
    val working: Boolean = false,
)

/** The progress screen's state: two regions, each loaded by itself (one that fails leaves the other as it is). */
public data class ProgressState(
    val badges: BadgesState = BadgesState(),
    val health: HealthState = HealthState(),
)

/**
 * The progress screen of one account: [Route.Progress]. Made by [AppModel.progress]. `GET /me/badges` and
 * `GET /me/health-milestones` through `services.apiFor(me.id)`, each by itself, each with only its newest load shown.
 * Nothing about another user is asked or shown.
 *
 * **What was shown** is remembered ([ShownBadgesStore.remember]) only when the UI says that the celebration was on the
 * screen ([celebrationShown], called by the UI once it has drawn [BadgesState.celebration]): an answer that arrives
 * after [close] was never shown, and the next visit celebrates it. What is remembered is per account.
 *
 * @param clock the device's clock, for "awarded in the last 14 days" only.
 */
public class ProgressModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val shownBadges: ShownBadgesStore,
    private val clock: () -> Instant,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<ProgressState>
        get() = TODO("not built yet")

    /** Loads both regions. Called once; the job ends when both have answered. */
    public fun start(): Job = TODO("not built yet")

    /** The screen is gone: nothing more is asked, no answer changes the state, nothing more is remembered. */
    public fun close(): Unit = TODO("not built yet")

    /** "Try again" of the badges: loads the badges alone. */
    public fun retryBadges(): Job = TODO("not built yet")

    /** "Try again" of the health milestones: loads them alone. */
    public fun retryHealth(): Job = TODO("not built yet")

    /** The UI has drawn the celebration of [BadgesState.celebration]: its badges count as shown on this device. */
    public fun celebrationShown(): Job = TODO("not built yet")
}
