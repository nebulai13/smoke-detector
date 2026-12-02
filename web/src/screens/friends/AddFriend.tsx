import { useId, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { useFocusFirstInvalid } from '@/app/hooks';
import { checkCode, normalizeCode, type CodeProblem } from '@/app/invite';
import { Button } from '@/ui/Button';
import { TextField } from '@/ui/TextField';

// Adding a friend by the code they gave (FR-FRND-01). The code is trimmed and put in capitals, then checked before
// anything is sent: each problem with its own words at the field, which takes the focus. What the server answers is
// the screen's business (`onSend`); after a refusal the code stays, to be corrected.

/** What became of a code that was sent: `invalid` when the server finds the code itself wrong (a 422). */
export type SendOutcome = 'sent' | 'refused' | 'invalid';

interface AddFriendProps {
  busy: boolean;
  /** Sends the code; `null` when another request is on its way and nothing was sent. */
  onSend: (code: string) => Promise<SendOutcome | null>;
}

export function AddFriend({ busy, onSend }: AddFriendProps) {
  const { t } = useTranslation();
  const heading = useId();
  const [typed, setTyped] = useState('');
  const [problem, setProblem] = useState<CodeProblem | null>(null);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const input = useRef<HTMLInputElement>(null);
  useFocusFirstInvalid(form, checked);

  const words: Record<CodeProblem, string> = {
    required: t('friends.codeRequired'),
    format: t('friends.codeFormat'),
    ambiguous: t('friends.codeAmbiguous'),
  };

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const code = normalizeCode(typed);
    const found = checkCode(code);
    setProblem(found);
    if (found !== null) {
      setChecked((count) => count + 1);

      return;
    }
    setTyped(code);
    const outcome = await onSend(code);
    if (outcome === 'sent') {
      setTyped('');
      input.current?.focus();
    } else if (outcome === 'invalid') {
      setProblem('format');
      setChecked((count) => count + 1);
    }
  }

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('friends.addTitle')}
      </h2>
      <form ref={form} className="add-friend" noValidate onSubmit={(event) => void submit(event)}>
        <TextField
          ref={input}
          label={t('friends.code')}
          hint={t('friends.codeHint')}
          error={problem === null ? undefined : words[problem]}
          name="invite-code"
          autoComplete="off"
          autoCapitalize="characters"
          autoCorrect="off"
          spellCheck={false}
          required
          value={typed}
          onChange={(event) => {
            setTyped(event.target.value);
            setProblem(null);
          }}
        />
        <Button type="submit" busy={busy}>
          {t('friends.send')}
        </Button>
      </form>
    </section>
  );
}
