package org.smokedetector.screens

// Slice 3: what the friends, duels and leagues screens share (SRS FR-FRND-01 to 04, FR-COMP-01 to 09, FR-GAME-09,
// FR-SOC-03; HLD §4.7 to §4.9, §6.2 "The main menu", "The friends screen", "The invite link", "The duels screen",
// "The leagues screen"). Declarations only: the models are not built yet.

/**
 * A [Text] argument for a whole number the UI writes with the grouping of the language it speaks: "1,250" in English,
 * "1.250" in German (the web's `{{xp, number}}`). Used for XP, which pass a thousand; the counts inside sentences are
 * `%d` (android/README.md, slice 2: "Numbers inside sentences").
 */
public data class Amount(val value: Int)

/**
 * A [Text] argument for a local day (`YYYY-MM-DD`) with its year: "22 November 2026" in English (the British order),
 * "22. November 2026" in German, in UTC (the web's `dayMonthAndYear`). Never the device's clock or zone. The day without
 * the year is slice 2's [DayAndMonth].
 */
public data class DayMonthAndYear(val date: String)

/**
 * A [Text] argument for a rank said as an ordinal ("2nd", "2."). The UI picks the words by the ordinal plural rules of
 * the language it speaks (`android.icu.text.PluralRules.forLocale(locale, PluralType.ORDINAL)`, API 24):
 * [StringKey.LeaguesOrdinalOne] for `one`, [StringKey.LeaguesOrdinalTwo] for `two`, [StringKey.LeaguesOrdinalFew] for
 * `few`, [StringKey.LeaguesOrdinalOther] otherwise, each with [rank] (the web's `ordinal` in `screens/leagues/words.ts`).
 * English: 1st, 2nd, 3rd, 4th, 11th, 12th, 13th, 21st, 22nd; German has only `other`: "2.".
 */
public data class Ordinal(val rank: Int)

/**
 * The five entries of the main menu of the signed-in app (HLD §6.2 "The main menu", `nav.*`), in their order: "Today"
 * (the dashboard), "Friends", "Duels", "Leagues", "More". [words] is the entry's name; [route] the screen it opens.
 * The menu's own name is [StringKey.NavLabel] ("Main"). The onboarding has no menu.
 */
public enum class MainTab(public val route: Route, public val words: StringKey) {
    Today(Route.Home, StringKey.NavToday),
    Friends(Route.Friends, StringKey.NavFriends),
    Duels(Route.Duels, StringKey.NavDuels),
    Leagues(Route.Leagues, StringKey.NavLeagues),
    More(Route.More, StringKey.NavMore),
}

/**
 * An invite link that was opened (FR-FRND-01, HLD §6.2 "The invite link"), held in memory by [AppModel] (never on the
 * device's storage) until the friends screen sends it, once. [code] is `null` for a link whose code cannot be sent
 * ("This invite link is not complete…", [StringKey.FriendsLinkBroken]).
 */
public data class HeldInvite(val code: String?)

/**
 * The badges this version has words for (`BadgeKey` of the contract, in its order: the order a friend's card shows
 * them in, whatever order the server sends). A key the server sends that is not here is left out (FR-FRND-03).
 */
public enum class BadgeKey(public val wire: String, public val words: StringKey) {
    FirstCheckIn("first_check_in", StringKey.BadgeFirstCheckIn),
    FirstSmokeFreeDay("first_smoke_free_day", StringKey.BadgeFirstSmokeFreeDay),
    CheckInStreak7("check_in_streak_7", StringKey.BadgeCheckInStreak7),
    CheckInStreak30("check_in_streak_30", StringKey.BadgeCheckInStreak30),
    CheckInStreak100("check_in_streak_100", StringKey.BadgeCheckInStreak100),
    CheckInStreak365("check_in_streak_365", StringKey.BadgeCheckInStreak365),
    UnderLimitStreak7("under_limit_streak_7", StringKey.BadgeUnderLimitStreak7),
    UnderLimitStreak30("under_limit_streak_30", StringKey.BadgeUnderLimitStreak30),
    LimitHalved("limit_halved", StringKey.BadgeLimitHalved),
    TargetReached("target_reached", StringKey.BadgeTargetReached),
    FirstDuelWon("first_duel_won", StringKey.BadgeFirstDuelWon),
    FiveDuelsWon("five_duels_won", StringKey.BadgeFiveDuelsWon),
    LeagueChampionWeek("league_champion_week", StringKey.BadgeLeagueChampionWeek),
    LeagueChampionMonth("league_champion_month", StringKey.BadgeLeagueChampionMonth),
    LeagueChampionQuarter("league_champion_quarter", StringKey.BadgeLeagueChampionQuarter),
    LeagueChampionHalfYear("league_champion_half_year", StringKey.BadgeLeagueChampionHalfYear),
    Cheerleader("cheerleader", StringKey.BadgeCheerleader),
}

/**
 * The health milestones this version knows (`HealthMilestoneKey`, in its order). Of a friend only the time is said
 * ([time], "2 weeks"), never what it means for the body (FR-GAME-09, LEG-04). A key not here is left out.
 */
public enum class HealthMilestoneKey(public val wire: String, public val time: StringKey) {
    HeartRate("heart_rate", StringKey.MilestoneTimeHeartRate),
    CarbonMonoxide("carbon_monoxide", StringKey.MilestoneTimeCarbonMonoxide),
    Circulation("circulation", StringKey.MilestoneTimeCirculation),
    Breathing("breathing", StringKey.MilestoneTimeBreathing),
    HeartDiseaseHalved("heart_disease_halved", StringKey.MilestoneTimeHeartDiseaseHalved),
    Stroke("stroke", StringKey.MilestoneTimeStroke),
    LungCancerHalved("lung_cancer_halved", StringKey.MilestoneTimeLungCancerHalved),
    HeartDiseaseGone("heart_disease_gone", StringKey.MilestoneTimeHeartDiseaseGone),
}
