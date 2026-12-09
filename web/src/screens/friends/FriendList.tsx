import { forwardRef, useId, type MouseEvent } from 'react';
import { useTranslation } from 'react-i18next';

import type { Friend } from '@/app/useFriends';
import { Button } from '@/ui/Button';

// The friends and what friends see of each other (FR-FRND-03; HLD §4.7): name, level, XP, the two streaks and how
// many badges, as the server stored them. Never a count, a limit or the baseline: the contract has none of them.

interface FriendListProps {
  friends: Friend[];
  /** The action on its way (`remove:<id>`, `block:<id>`), whose button is busy. */
  working: string | null;
  /** Something of the screen is on its way: no other action can start (a question neither). */
  locked: boolean;
  onRemove: (friend: Friend, event: MouseEvent<HTMLButtonElement>) => void;
  onBlock: (friend: Friend, event: MouseEvent<HTMLButtonElement>) => void;
}

/** The ref is the heading of the list: the focus goes there when the button that had it is gone. */
export const FriendList = forwardRef<HTMLHeadingElement, FriendListProps>(function FriendList({ friends, working, locked, onRemove, onBlock }, ref) {
  const { t } = useTranslation();
  const heading = useId();

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 ref={ref} id={heading} className="section-title" tabIndex={-1}>
        {t('friends.listTitle')}
      </h2>
      {friends.length === 0 ? (
        <p className="muted">{t('friends.none')}</p>
      ) : (
        <ul className="people">
          {friends.map((friend) => {
            const { userId, displayName: name } = friend.user;

            return (
              <li key={userId} className="person">
                <p className="person__name">{name}</p>
                <p className="person__facts">
                  <span className="fact fact--xp">{t('friends.level', { level: friend.level })}</span>{' '}
                  <span className="fact fact--xp">{t('friends.xp', { xp: friend.xp })}</span>{' '}
                  <span className="fact fact--streak">{t('friends.checkInStreak', { count: friend.checkInStreak.current })}</span>{' '}
                  <span className="fact fact--streak">{t('friends.underLimitStreak', { count: friend.underLimitStreak.current })}</span>{' '}
                  <span className="fact fact--xp">{t('friends.badges', { count: friend.badges.length })}</span>
                </p>
                <div className="person__actions">
                  <Button
                    variant="secondary"
                    aria-label={t('friends.removeName', { name })}
                    busy={working === `remove:${userId}`}
                    disabled={locked}
                    onClick={(event) => {
                      onRemove(friend, event);
                    }}
                  >
                    {t('friends.remove')}
                  </Button>
                  <Button
                    variant="quiet"
                    aria-label={t('friends.blockName', { name })}
                    busy={working === `block:${userId}`}
                    disabled={locked}
                    onClick={(event) => {
                      onBlock(friend, event);
                    }}
                  >
                    {t('friends.block')}
                  </Button>
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
});
