package org.smokedetector.screens

import kotlinx.serialization.Serializable
import org.smokedetector.core.logging.Day

// Slice 2: the shapes of `api/openapi.yaml` the dashboard works with (`GET /me/dashboard`, `GET /days`,
// `POST /days/{date}/check-in`, `GET /nudges`). `Day` is the core's (`org.smokedetector.core.logging.Day`), the same
// shape the sync answers with. Members a later version of the server adds are ignored when an answer is read
// (`contractJson`).

/** `Streak` of the contract. */
@Serializable
public data class Streak(val current: Int, val longest: Int)

/** `Progress.level` of the contract. */
@Serializable
public data class ProgressLevel(val number: Int, val xpIntoLevel: Int, val xpForNextLevel: Int)

/** `Progress` of the contract: as the server has it (FR-GAME-06); the app never works out XP itself. */
@Serializable
public data class Progress(
    val checkInStreak: Streak,
    val underLimitStreak: Streak,
    val freezes: Int,
    val xp: Int,
    val level: ProgressLevel,
    val provisional: Boolean,
)

/** `Dashboard` of the contract (`GET /me/dashboard`). */
@Serializable
public data class Dashboard(val today: Day, val progress: Progress)

/** `DayList` of the contract (`GET /days`). */
@Serializable
public data class DayList(val days: List<Day>)

/**
 * `DayEvent` of the contract. [type] is kept as the server wrote it: new values may be added, and an app ignores what
 * it does not know (the dashboard maps the known ones to [DayEventType]). [value] is absent for the types without one.
 */
@Serializable
public data class DayEvent(val type: String, val value: Int? = null)

/** `CheckInResult` of the contract (`POST /days/{date}/check-in`). */
@Serializable
public data class CheckInResult(val day: Day, val events: List<DayEvent>, val progress: Progress)

/** `PublicUser` of the contract. `avatar` is an `AvatarKey`, kept as text (no artwork in the app yet). */
@Serializable
public data class PublicUser(val userId: String, val displayName: String, val avatar: String)

/** `ReceivedNudge` of the contract: a nudge has no time and no text. */
@Serializable
public data class ReceivedNudge(val user: PublicUser)

/** `Nudges` of the contract (`GET /nudges`). */
@Serializable
public data class Nudges(val nudges: List<ReceivedNudge>)
