import { useId, type MouseEvent } from 'react';
import { useTranslation } from 'react-i18next';

import type { BlockedUser, FriendRequest, PublicUser } from '@/app/useFriends';
import { Button } from '@/ui/Button';

// The open requests in both directions and the blocks (FR-FRND-01, FR-FRND-02). Of somebody who only asked, or was
// only asked, the user sees the name and nothing else. Each list is there only when it has somebody in it.

interface IncomingProps {
  requests: FriendRequest[];
  working: string | null;
  /** Something of the screen is on its way: no other action can start. */
  locked: boolean;
  onAccept: (user: PublicUser) => void;
  onDecline: (user: PublicUser) => void;
  onBlock: (user: PublicUser, event: MouseEvent<HTMLButtonElement>) => void;
}

export function IncomingRequests({ requests, working, locked, onAccept, onDecline, onBlock }: IncomingProps) {
  const { t } = useTranslation();
  const heading = useId();

  if (requests.length === 0) {
    return null;
  }

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('friends.incomingTitle')}
      </h2>
      <ul role="list" className="people">
        {requests.map(({ user }) => {
          const name = user.displayName;

          return (
            <li key={user.userId} className="person">
              <p className="person__line">{t('friends.incoming', { name })}</p>
              <div className="person__actions">
                <Button
                  aria-label={t('friends.acceptName', { name })}
                  busy={working === `accept:${user.userId}`}
                  disabled={locked}
                  onClick={() => {
                    onAccept(user);
                  }}
                >
                  {t('friends.accept')}
                </Button>
                <Button
                  variant="secondary"
                  aria-label={t('friends.declineName', { name })}
                  busy={working === `decline:${user.userId}`}
                  disabled={locked}
                  onClick={() => {
                    onDecline(user);
                  }}
                >
                  {t('friends.decline')}
                </Button>
                <Button
                  variant="quiet"
                  aria-label={t('friends.blockName', { name })}
                  busy={working === `block:${user.userId}`}
                  disabled={locked}
                  onClick={(event) => {
                    onBlock(user, event);
                  }}
                >
                  {t('friends.block')}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

interface OutgoingProps {
  requests: FriendRequest[];
  working: string | null;
  /** Something of the screen is on its way: no other action can start. */
  locked: boolean;
  onWithdraw: (user: PublicUser) => void;
}

export function OutgoingRequests({ requests, working, locked, onWithdraw }: OutgoingProps) {
  const { t } = useTranslation();
  const heading = useId();

  if (requests.length === 0) {
    return null;
  }

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('friends.outgoingTitle')}
      </h2>
      <ul role="list" className="people">
        {requests.map(({ user }) => {
          const name = user.displayName;

          return (
            <li key={user.userId} className="person">
              <p className="person__line">{t('friends.outgoing', { name })}</p>
              <div className="person__actions">
                <Button
                  variant="secondary"
                  aria-label={t('friends.withdrawName', { name })}
                  busy={working === `withdraw:${user.userId}`}
                  disabled={locked}
                  onClick={() => {
                    onWithdraw(user);
                  }}
                >
                  {t('friends.withdraw')}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

interface BlockedProps {
  blocked: BlockedUser[];
  working: string | null;
  /** Something of the screen is on its way: no other action can start. */
  locked: boolean;
  onUnblock: (user: PublicUser) => void;
}

/** Only the one who blocked sees the block (HLD §4.7). Lifting it does not bring the friendship back. */
export function BlockedList({ blocked, working, locked, onUnblock }: BlockedProps) {
  const { t } = useTranslation();
  const heading = useId();

  if (blocked.length === 0) {
    return null;
  }

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('friends.blockedTitle')}
      </h2>
      <p className="muted">{t('friends.blockedText')}</p>
      <ul role="list" className="people">
        {blocked.map(({ user }) => {
          const name = user.displayName;

          return (
            <li key={user.userId} className="person person--row">
              <p className="person__name">{name}</p>
              <Button
                variant="secondary"
                aria-label={t('friends.unblockName', { name })}
                busy={working === `unblock:${user.userId}`}
                disabled={locked}
                onClick={() => {
                  onUnblock(user);
                }}
              >
                {t('friends.unblock')}
              </Button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
