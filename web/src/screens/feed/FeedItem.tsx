import { useTranslation } from 'react-i18next';

import type { FeedEntry, ReactionKey } from '@/app/useFeed';
import { LiveStatus } from '@/ui/Notice';

import { EMOJI, isKnownReaction, REACTIONS } from './words';

// One entry of the feed (FR-SOC-01, FR-SOC-02): its sentence, then either the user's own reaction to an entry of
// somebody else, or who reacted to an entry of the user's own. Never both: the server sends the reactions of others
// only to the owner of the entry, and the owner cannot react to it.

interface FeedItemProps {
  entry: FeedEntry;
  sentence: string;
  /** The reaction on its way (`<entry id>:<reaction>`), whose button is busy. */
  working: string | null;
  /** Something of the screen is on its way: no other reaction can start. */
  locked: boolean;
  /** What the last reaction to this entry earned, to be said in the entry; `null` when there is nothing to say. */
  earned: number | null;
  onReact: (entry: FeedEntry, reaction: ReactionKey, button: HTMLButtonElement) => void;
}

export function FeedItem({ entry, sentence, working, locked, earned, onReact }: FeedItemProps) {
  const { t } = useTranslation();

  if (entry.mine) {
    const reactions = entry.reactions.filter((reaction) => isKnownReaction(reaction.reaction));

    return (
      <li className="feed-entry">
        <p className="feed-entry__text">{sentence}</p>
        {reactions.length === 0 ? null : (
          <ul role="list" className="feed-entry__reactions" aria-label={t('feed.reactions')}>
            {reactions.map(({ user, reaction }) => (
              // One reaction per user and entry (FR-SOC-02): the user is the key.
              <li key={user.userId}>
                <span aria-hidden="true">{EMOJI[reaction]}</span> {t(`feed.reacted.${reaction}`, { name: user.displayName })}
              </li>
            ))}
          </ul>
        )}
      </li>
    );
  }

  return (
    <li className="feed-entry">
      <p className="feed-entry__text">{sentence}</p>
      {/* Named with the entry's sentence: going from button to button, a screen reader says which entry they are for. */}
      <div className="toggles feed-entry__react" role="group" aria-label={t('feed.yourReaction', { sentence })}>
        {REACTIONS.map((reaction) => {
          const words = t(`feed.reaction.${reaction}`);
          const busy = working === `${entry.id}:${reaction}`;

          return (
            <button
              key={reaction}
              type="button"
              className="toggle reaction"
              // The name without the emoji, which a screen reader would read out as a word of its own.
              aria-label={words}
              aria-pressed={entry.myReaction === reaction}
              aria-busy={busy || undefined}
              disabled={locked}
              onClick={(event) => {
                onReact(entry, reaction, event.currentTarget);
              }}
            >
              <span aria-hidden="true">{EMOJI[reaction]}</span> {words}
            </button>
          );
        })}
      </div>
      {/* In the page from the start, so that what a reaction earned is read out when it appears. Text without a
          paragraph: the entry's one paragraph is its sentence. */}
      <LiveStatus>{earned === null ? null : t('feed.earned', { xp: earned })}</LiveStatus>
    </li>
  );
}
