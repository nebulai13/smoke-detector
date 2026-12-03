import type { TFunction } from 'i18next';

import { isKnownBadge, isKnownMilestone } from '@/app/achievements';
import type { FeedEntry, ReactionKey } from '@/app/useFeed';

// The words of a feed entry (FR-SOC-01). The sentence says only what the server sent: the name, and the level, the
// badge, the milestone or the opponent of the entry. Nothing is worked out, and no time is said (FR-FRND-03).

type T = TFunction<'translation'>;

/** The reactions of the contract, in the order of the buttons. */
export const REACTIONS: readonly ReactionKey[] = ['cheer', 'strong', 'keep_going'];

/** Each reaction is shown with its emoji (SRS FR-SOC-02); the same in every language, so not among the texts. */
export const EMOJI: Record<ReactionKey, string> = {
  cheer: '👏',
  strong: '💪',
  keep_going: '🔥',
};

/** Whether this version knows the reaction (a newer server may send one it does not). */
export const isKnownReaction = (key: string): key is ReactionKey => Object.hasOwn(EMOJI, key);

/**
 * The sentence of an entry, spoken to the user for an own one; `null` for an entry this version cannot tell: a type,
 * badge or milestone it does not know, or one without the value its type needs (a level-up without a level).
 */
export function sentenceOf(entry: FeedEntry, t: T): string | null {
  const name = entry.user.displayName;
  const { mine } = entry;
  const opponent = entry.opponent?.displayName;
  // `type` is checked as a string: the contract says a later server may send types this version does not have.
  const type: string = entry.type;

  switch (type) {
    case 'level_up': {
      const { level } = entry;
      if (level === null) {
        return null;
      }

      return mine ? t('feed.levelUpMine', { level }) : t('feed.levelUp', { name, level });
    }
    case 'badge_earned': {
      if (entry.badge === null || !isKnownBadge(entry.badge)) {
        return null;
      }
      const badge = t(`badges.name.${entry.badge}`);

      return mine ? t('feed.badgeMine', { badge }) : t('feed.badge', { name, badge });
    }
    case 'duel_won':
      if (opponent === undefined) {
        return mine ? t('feed.duelWonAnonymousMine') : t('feed.duelWonAnonymous', { name });
      }

      return mine ? t('feed.duelWonMine', { opponent }) : t('feed.duelWon', { name, opponent });
    case 'duel_draw':
      if (opponent === undefined) {
        return mine ? t('feed.duelDrawAnonymousMine') : t('feed.duelDrawAnonymous', { name });
      }

      return mine ? t('feed.duelDrawMine', { opponent }) : t('feed.duelDraw', { name, opponent });
    case 'health_milestone': {
      if (entry.milestone === null || !isKnownMilestone(entry.milestone)) {
        return null;
      }
      const milestone = t(`milestones.name.${entry.milestone}`);

      return mine ? t('feed.milestoneMine', { milestone }) : t('feed.milestone', { name, milestone });
    }
    default:
      return null;
  }
}
