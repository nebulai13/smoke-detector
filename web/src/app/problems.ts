import type { TFunction } from 'i18next';

import { ApiProblem, NetworkError } from '@/core/api/errors';

// What went wrong, in the words of the app (FR-I18N-01). The one place that turns an error of a request into
// text: decided by status, `type` and the `code` of a field, never by the server's `title`, `message` or
// `detail` (English, for developers, and possibly telling more than a user should read).

export { ApiProblem, NetworkError };

/** The fields the screens have, with words of their own for each code of the contract. */
export type FieldName =
  | 'email'
  | 'displayName'
  | 'password'
  | 'startingBaseline'
  | 'target'
  | 'timeZone'
  | 'reminderTime'
  | 'quietHours.from'
  | 'quietHours.until';

export type FieldErrors = Partial<Record<FieldName, string>>;

/** The errors without the one of a field (it is being corrected). */
export function without(errors: FieldErrors, field: FieldName): FieldErrors {
  const rest = { ...errors };
  delete rest[field];

  return rest;
}

export interface Explained {
  /** For an alert of the screen; `null` when the fields say it all. */
  message: string | null;
  /** Per field of the screen, shown at that field. */
  fields: FieldErrors;
}

type T = TFunction<'translation'>;

export const isProblem = (error: unknown, type: string): error is ApiProblem => error instanceof ApiProblem && error.type === type;

/**
 * Whether the answer to a mail link's token means that this link cannot work, whatever is tried again: the token
 * is unknown, used or expired (`invalid_token`), the server finds the token itself wrong (a 422 on the field
 * `token`: a mail program may have added something to the link), or it cannot read the request at all (a 400
 * `malformed_json` or `bad_request`). Trying again would send the same token.
 */
export function isDeadLink(error: unknown): error is ApiProblem {
  if (!(error instanceof ApiProblem)) {
    return false;
  }
  if (error.type === 'invalid_token') {
    return true;
  }
  if (error.status === 400 && (error.type === 'malformed_json' || error.type === 'bad_request')) {
    return true;
  }

  return error.status === 422 && (error.errors ?? []).some((fieldError) => fieldError.field === 'token');
}

/** Whole minutes to wait, rounded up, at least one. */
export function minutesToWait(retryAfterSeconds: number): number {
  return Math.max(1, Math.ceil(retryAfterSeconds / 60));
}

/**
 * The longest wait the limits of one device can ask for (the contract's note "Login limits"): 15 minutes. A longer
 * `Retry-After` on a login comes from the limit per address over all devices, which only somebody guessing from many
 * places at once can reach. The owner of the address is locked out then too, and a password reset clears it.
 */
export const DEVICE_LIMIT_SECONDS = 15 * 60;

/** Whether a refused login means "this address is locked for everybody for now" (see `DEVICE_LIMIT_SECONDS`). */
export function isAddressLocked(error: unknown): error is ApiProblem & { retryAfterSeconds: number } {
  return error instanceof ApiProblem && error.status === 429 && error.retryAfterSeconds !== undefined && error.retryAfterSeconds > DEVICE_LIMIT_SECONDS;
}

function fieldWords(t: T, field: FieldName, code: string): string {
  switch (field) {
    case 'email':
      switch (code) {
        case 'required':
          return t('field.email.required');
        case 'invalid_format':
          return t('field.email.invalid_format');
        case 'too_long':
          return t('field.email.too_long');
        default:
          return t('field.other');
      }
    case 'displayName':
      switch (code) {
        case 'required':
          return t('field.displayName.required');
        case 'too_short':
          return t('field.displayName.too_short');
        case 'too_long':
          return t('field.displayName.too_long');
        case 'invalid_format':
          return t('field.displayName.invalid_format');
        default:
          return t('field.other');
      }
    case 'password':
      switch (code) {
        case 'required':
          return t('field.password.required');
        case 'too_short':
          return t('field.password.too_short');
        case 'too_long':
          return t('field.password.too_long');
        case 'invalid_format':
          return t('field.password.invalid_format');
        default:
          return t('field.other');
      }
    case 'startingBaseline':
      switch (code) {
        case 'required':
          return t('field.startingBaseline.required');
        case 'wrong_type':
        case 'out_of_range':
          return t('field.startingBaseline.out_of_range');
        case 'baseline_already_set':
          return t('field.startingBaseline.baseline_already_set');
        default:
          return t('field.other');
      }
    case 'target':
      switch (code) {
        case 'required':
          return t('field.target.required');
        case 'wrong_type':
          return t('field.target.wrong_type');
        case 'out_of_range':
        case 'must_be_below_baseline':
          return t('field.target.must_be_below_baseline');
        case 'goal_target_mismatch':
          return t('field.target.goal_target_mismatch');
        default:
          return t('field.other');
      }
    case 'timeZone':
      // `invalid_value`: a zone newer than the server's tz database (the contract says to fall back to a neighbour).
      return code === 'invalid_value' ? t('field.timeZone.invalid_value') : t('field.other');
    case 'reminderTime':
      return code === 'invalid_format' ? t('field.reminderTime.invalid_format') : t('field.other');
    case 'quietHours.from':
    case 'quietHours.until':
      return code === 'invalid_format' ? t('field.quietTime.invalid_format') : t('field.other');
  }
}

/**
 * The words for an error of a request. `fields` names the fields the screen shows: a field error of the server
 * on any other field is said in the alert instead, in general words.
 */
export function explain(error: unknown, t: T, fields: readonly FieldName[] = []): Explained {
  if (error instanceof NetworkError) {
    return { message: t('problem.noConnection'), fields: {} };
  }
  if (!(error instanceof ApiProblem)) {
    return { message: t('problem.unexpected'), fields: {} };
  }
  if (error.status === 429 || error.type === 'rate_limited') {
    const message =
      error.retryAfterSeconds === undefined ? t('problem.rateLimitedLater') : t('problem.rateLimited', { count: minutesToWait(error.retryAfterSeconds) });

    return { message, fields: {} };
  }
  if (error.type === 'invalid_credentials') {
    return { message: t('problem.invalidCredentials'), fields: {} };
  }
  if (error.status >= 500) {
    return { message: t('problem.server'), fields: {} };
  }
  if (error.status === 422 && error.errors !== undefined && error.errors.length > 0) {
    const shown: FieldErrors = {};
    let elsewhere = false;
    for (const { field, code } of error.errors) {
      const name = fields.find((candidate) => candidate === field);
      if (name === undefined) {
        elsewhere = true;
      } else {
        shown[name] ??= fieldWords(t, name, code);
      }
    }

    return { message: elsewhere ? t('problem.unexpected') : t('problem.checkFields'), fields: shown };
  }

  return { message: t('problem.unexpected'), fields: {} };
}

/**
 * The words for an error of a request of the friends screen (FR-FRND-01 to FR-FRND-04): its own problem types, and
 * `explain()` for everything else. `name` is the person the request was about, when there is one.
 */
export function explainFriends(error: unknown, t: T, name = ''): string {
  if (error instanceof ApiProblem) {
    switch (error.type) {
      case 'invite_not_found':
        return t('friends.problem.inviteNotFound');
      case 'own_invite':
        return t('friends.problem.ownInvite');
      case 'already_friends':
        return t('friends.problem.alreadyFriends');
      case 'friend_limit_reached':
        return t('friends.problem.limit');
      case 'friend_not_found':
        return t('friends.problem.friendGone', { name });
      case 'friend_request_not_found':
        return t('friends.problem.requestGone');
      case 'block_not_found':
        return t('friends.problem.blockGone', { name });
    }
  }

  return explain(error, t).message ?? t('problem.unexpected');
}

/** Whether an error says that the lists of the friends screen are out of date (somebody else changed them). */
export const isStaleFriends = (error: unknown): boolean =>
  isProblem(error, 'friend_not_found') || isProblem(error, 'friend_request_not_found') || isProblem(error, 'block_not_found');

/**
 * The words for an error of a request of the duels screen (FR-COMP-01, FR-COMP-05): its own problem types, and
 * `explain()` for everything else.
 */
export function explainDuels(error: unknown, t: T): string {
  if (error instanceof ApiProblem) {
    switch (error.type) {
      case 'duel_exists':
        return t('duels.problem.exists');
      case 'duel_limit_reached':
        return t('duels.problem.limit');
      case 'friend_not_found':
        return t('duels.problem.notFriends');
      case 'duel_not_open':
        return t('duels.problem.notOpen');
      case 'duel_not_found':
        return t('duels.problem.notFound');
      case 'plan_required':
        return t('duels.problem.planRequired');
    }
  }

  return explain(error, t).message ?? t('problem.unexpected');
}

/** Whether an error says that the lists of the duels screen are out of date (somebody else changed them). */
export const isStaleDuels = (error: unknown): boolean =>
  ['duel_exists', 'duel_limit_reached', 'friend_not_found', 'duel_not_open', 'duel_not_found'].some((type) => isProblem(error, type));

/**
 * The words for a league that could not be loaded (FR-COMP-06): `plan_required` in words of its own, `explain()` for
 * everything else. `league_not_found` is no failure: the screen says that there is no league in that period.
 */
export function explainLeagues(error: unknown, t: T): string {
  if (isProblem(error, 'plan_required')) {
    return t('leagues.problem.planRequired');
  }

  return explain(error, t).message ?? t('problem.unexpected');
}

/**
 * Whether an error is the daily limit of reactions and nudges together (FR-SOC-04, HLD §4.12): on these two requests
 * a 429 means that limit, which ends with the day in UTC. It is said as such, not as a wait in minutes.
 */
const isSocialLimit = (error: unknown): boolean => error instanceof ApiProblem && error.status === 429;

/**
 * The words for an error of a reaction in the feed (FR-SOC-02, FR-SOC-04): the daily limit and the feed's own problem
 * types, `explain()` for everything else.
 */
export function explainFeed(error: unknown, t: T): string {
  if (isSocialLimit(error)) {
    return t('social.limit');
  }
  if (isProblem(error, 'feed_entry_not_found')) {
    return t('feed.problem.entryGone');
  }
  if (isProblem(error, 'own_feed_entry')) {
    return t('feed.problem.ownEntry');
  }

  return explain(error, t).message ?? t('problem.unexpected');
}

/** Whether an error says that the feed shown is out of date (the entry is not in the user's feed any more). */
export const isStaleFeed = (error: unknown): boolean => isProblem(error, 'feed_entry_not_found');

/**
 * The words for a nudge that was not taken (FR-SOC-03, FR-SOC-04): the daily limit, and `explainFriends()` for
 * everything else (`friend_not_found` names the friend). `already_nudged` is no error: the screen says it in place.
 */
export function explainNudge(error: unknown, t: T, name: string): string {
  if (isSocialLimit(error)) {
    return t('social.limit');
  }

  return explainFriends(error, t, name);
}

/** Whether a 422 says that a consent text changed since the page was loaded (LEG-03). */
export function isOutdatedConsent(error: unknown): boolean {
  return (
    error instanceof ApiProblem &&
    (error.errors ?? []).some((fieldError) => fieldError.code === 'outdated_version' && fieldError.field.startsWith('consents.'))
  );
}
