import { forwardRef, useEffect, useId, useRef, type MouseEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { BADGE_KEYS, MILESTONE_KEYS } from '@/app/achievements';
import type { Friend } from '@/app/useFriends';
import { Button } from '@/ui/Button';

// The friends and what friends see of each other (FR-FRND-03, FR-GAME-09; HLD §4.7): name, level, XP, the two
// streaks, the badges by name and the health milestones the friend lets friends see, in the app's own order. Never a
// count, a limit or the baseline: the contract has none of them. Never when a badge was earned, and of a milestone
// only its time: what it means for the body is the friend's own business (LEG-04).
//
// An empty list of milestones means "none reached" or "kept private", and the screen cannot tell which: so it says
// nothing at all, rather than suggest either about a friend.
//
// Every friend can be nudged (FR-SOC-03). Once a nudge was taken, or the friend was nudged today already, a sentence
// stands where the button was, until the screen is loaded anew. It never says whether the nudge arrived: the server
// does not tell, so that nobody learns from a nudge whether a friend has checked in.

/** What became of the user's nudge of a friend, as far as the app knows: `sent` (taken), `already` (nudged before). */
export type Nudged = 'sent' | 'already';

interface FriendListProps {
  friends: Friend[];
  /** The action on its way (`nudge:<id>`, `remove:<id>`, `block:<id>`), whose button is busy. */
  working: string | null;
  /** Something of the screen is on its way: no other action can start (a question neither). */
  locked: boolean;
  /** The friends nudged in this visit of the screen, by user id. */
  nudged: ReadonlyMap<string, Nudged>;
  onNudge: (friend: Friend) => void;
  onRemove: (friend: Friend, event: MouseEvent<HTMLButtonElement>) => void;
  onBlock: (friend: Friend, event: MouseEvent<HTMLButtonElement>) => void;
}

/** The ref is the heading of the list: the focus goes there when the button that had it is gone. */
export const FriendList = forwardRef<HTMLHeadingElement, FriendListProps>(function FriendList({ friends, working, locked, nudged, onNudge, onRemove, onBlock }, ref) {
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
        <ul role="list" className="people">
          {friends.map((friend) => {
            const { userId, displayName: name } = friend.user;
            const nudge = nudged.get(userId);
            // In the app's own order, never in the order they arrive: friends may see which badges somebody holds
            // but never when they were earned (FR-FRND-03), and an order of arrival could say which came first.
            // Each key once, whatever the server sends. A newer server may send keys this version has no words for:
            // they are left out, and the number counts only what is shown, so the number and the list never disagree.
            const badges = BADGE_KEYS.filter((key) => friend.badges.includes(key));
            const milestones = MILESTONE_KEYS.filter((key) => friend.healthMilestones.includes(key));

            return (
              <li key={userId} className="person">
                <p className="person__name">{name}</p>
                <p className="person__facts">
                  <span className="fact fact--xp">{t('friends.level', { level: friend.level })}</span>{' '}
                  <span className="fact fact--xp">{t('friends.xp', { xp: friend.xp })}</span>{' '}
                  <span className="fact fact--streak">{t('friends.checkInStreak', { count: friend.checkInStreak.current })}</span>{' '}
                  <span className="fact fact--streak">{t('friends.underLimitStreak', { count: friend.underLimitStreak.current })}</span>{' '}
                  <span className="fact fact--xp">{t('friends.badges', { count: badges.length })}</span>
                </p>
                {/* The short lead is for the eye only: a screen reader hears the full name of the list instead, so
                    the two lines are told apart by words, not by the colour of their marks. */}
                {badges.length > 0 && (
                  <div className="seen">
                    <span className="seen__lead" aria-hidden="true">
                      {t('friends.badgesLead')}
                    </span>
                    <ul role="list" className="chips" aria-label={t('friends.badgesOf', { name })}>
                      {badges.map((badge) => (
                        <li key={badge} className="chip chip--badge">
                          {t(`badges.name.${badge}`)}
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
                {milestones.length > 0 && (
                  <div className="seen">
                    <span className="seen__lead" aria-hidden="true">
                      {t('friends.milestonesLead')}
                    </span>
                    <ul role="list" className="chips" aria-label={t('friends.milestonesOf', { name })}>
                      {milestones.map((milestone) => (
                        <li key={milestone} className="chip chip--milestone">
                          {t(`milestones.time.${milestone}`)}
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
                <div className="person__actions">
                  {nudge === undefined ? (
                    <Button
                      variant="secondary"
                      aria-label={t('friends.nudgeName', { name })}
                      busy={working === `nudge:${userId}`}
                      disabled={locked}
                      onClick={() => {
                        onNudge(friend);
                      }}
                    >
                      {t('friends.nudge')}
                    </Button>
                  ) : (
                    <NudgeNote text={nudge === 'sent' ? t('friends.nudged', { name }) : t('friends.alreadyNudged', { name })} />
                  )}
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

/**
 * The sentence in place of the nudge button. It appears only after the user nudged (nothing is kept across visits of
 * the screen), and the button that had the focus is gone with it: the sentence takes the focus, so the keyboard goes
 * on from here and a screen reader reads it (NFR-09).
 */
function NudgeNote({ text }: { text: string }) {
  const note = useRef<HTMLParagraphElement>(null);

  useEffect(() => {
    note.current?.focus();
  }, []);

  return (
    <p ref={note} className="person__note" tabIndex={-1}>
      {text}
    </p>
  );
}
