import type { components } from '@/api/schema';

// The badges and health milestones this version of the app has words for (`badges.name.<key>` and
// `milestones.name.<key>` in the texts). The contract says a later version of the API may add keys: a key that is
// not here is left out by whoever shows it, instead of showing a key or an empty name.

type Schemas = components['schemas'];
export type BadgeKey = Schemas['BadgeKey'];
export type HealthMilestoneKey = Schemas['HealthMilestoneKey'];

// Records, not lists: the compiler says when a key of the contract is missing here.
const BADGES: Record<BadgeKey, true> = {
  first_check_in: true,
  first_smoke_free_day: true,
  check_in_streak_7: true,
  check_in_streak_30: true,
  check_in_streak_100: true,
  check_in_streak_365: true,
  under_limit_streak_7: true,
  under_limit_streak_30: true,
  limit_halved: true,
  target_reached: true,
  first_duel_won: true,
  five_duels_won: true,
  league_champion_week: true,
  league_champion_month: true,
  league_champion_quarter: true,
  league_champion_half_year: true,
  cheerleader: true,
};

const MILESTONES: Record<HealthMilestoneKey, true> = {
  heart_rate: true,
  carbon_monoxide: true,
  circulation: true,
  breathing: true,
  heart_disease_halved: true,
  stroke: true,
  lung_cancer_halved: true,
  heart_disease_gone: true,
};

/** Whether this version knows the badge (a newer server may send one it does not). */
export const isKnownBadge = (key: string): key is BadgeKey => Object.hasOwn(BADGES, key);

/** Whether this version knows the health milestone (a newer server may send one it does not). */
export const isKnownMilestone = (key: string): key is HealthMilestoneKey => Object.hasOwn(MILESTONES, key);

/** Every badge of the contract, in the order of `BadgeKey` (the order of the record above). */
export const BADGE_KEYS: readonly BadgeKey[] = Object.keys(BADGES).filter(isKnownBadge);

/** Every health milestone of the contract, in the order of `HealthMilestoneKey`. */
export const MILESTONE_KEYS: readonly HealthMilestoneKey[] = Object.keys(MILESTONES).filter(isKnownMilestone);
