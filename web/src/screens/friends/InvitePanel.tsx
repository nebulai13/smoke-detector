import { forwardRef, useEffect, useId, useRef, useState, type MouseEvent } from 'react';
import { useTranslation } from 'react-i18next';

import type { Invite } from '@/app/useFriends';
import { Button } from '@/ui/Button';
import { LiveStatus } from '@/ui/Notice';
import { TextField } from '@/ui/TextField';

// The user's own invite code and its link (FR-FRND-01; HLD §4.7). "Copy the link" puts the link the server built
// on the clipboard. A browser that does not let the app do that (no permission, no secure context) gets the link
// in a read-only field, selected, to copy by hand. A new code is asked for behind a question (the screen asks it).

interface InvitePanelProps {
  invite: Invite;
  busy: boolean;
  /** Something of the screen is on its way: no new code (and no question about one). */
  locked: boolean;
  onRenew: (event: MouseEvent<HTMLButtonElement>) => void;
}

type Copied = { code: string; how: 'copied' | 'byHand' };

/** The ref is the "Get a new code" button: the focus goes back to it after the question. */
export const InvitePanel = forwardRef<HTMLButtonElement, InvitePanelProps>(function InvitePanel({ invite, busy, locked, onRenew }, ref) {
  const { t } = useTranslation();
  const heading = useId();
  const field = useRef<HTMLInputElement>(null);
  const [copied, setCopied] = useState<Copied | null>(null);
  // What was said about the copy belongs to the code it was said about: a new code starts without it.
  const how = copied?.code === invite.code ? copied.how : null;

  useEffect(() => {
    if (how === 'byHand') {
      field.current?.focus();
      field.current?.select();
    }
  }, [how]);

  async function copy() {
    const { code, url } = invite;
    try {
      await navigator.clipboard.writeText(url);
      setCopied({ code, how: 'copied' });
    } catch {
      // Refused, or no clipboard at all (`navigator.clipboard` is missing outside a secure context).
      setCopied({ code, how: 'byHand' });
    }
  }

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('friends.inviteTitle')}
      </h2>
      <p className="invite__code">
        <span className="invite__label">{t('friends.inviteCode')}</span> <strong className="invite__value">{invite.code}</strong>
      </p>
      <p className="muted">{t('friends.inviteText')}</p>
      <div className="stack">
        <Button onClick={() => void copy()}>{t('friends.copy')}</Button>
        <LiveStatus>{how === 'copied' ? <p>{t('friends.copied')}</p> : null}</LiveStatus>
        {how === 'byHand' ? (
          <TextField
            ref={field}
            label={t('friends.inviteLink')}
            hint={t('friends.inviteLinkHint')}
            readOnly
            value={invite.url}
            onFocus={(event) => {
              event.currentTarget.select();
            }}
          />
        ) : null}
        <Button ref={ref} variant="quiet" busy={busy} disabled={locked} onClick={onRenew}>
          {t('friends.renew')}
        </Button>
      </div>
    </section>
  );
});
