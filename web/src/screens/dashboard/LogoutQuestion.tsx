import { useEffect, useId, useRef } from 'react';
import { useTranslation } from 'react-i18next';

import { Button } from '@/ui/Button';

// Logging out with logs that could not be sent (NFR-03): they are lost with the logout, so it asks first. The
// safe answer ("Stay logged in") has the focus; Escape gives it too, wherever the focus is in the question.
//
// A modal for the keyboard (NFR-09): Tab and Shift+Tab go round the buttons of the question and never out to the
// page behind it. Where the focus goes after "Stay logged in" is the screen's business (back to "Log out").

interface LogoutQuestionProps {
  waiting: number;
  onStay: () => void;
  onLeave: () => void;
}

export function LogoutQuestion({ waiting, onStay, onLeave }: LogoutQuestionProps) {
  const { t } = useTranslation();
  const title = useId();
  const text = useId();
  const box = useRef<HTMLDivElement>(null);

  useEffect(() => {
    box.current?.querySelector<HTMLButtonElement>('[data-safe]')?.focus();
  }, []);

  return (
    <div className="dialog-backdrop">
      <div
        ref={box}
        className="dialog"
        role="alertdialog"
        aria-modal="true"
        aria-labelledby={title}
        aria-describedby={text}
        onKeyDown={(event) => {
          if (event.key === 'Escape') {
            event.preventDefault();
            onStay();

            return;
          }
          if (event.key !== 'Tab') {
            return;
          }
          const stops = [...(box.current?.querySelectorAll<HTMLElement>('button:not([disabled]), [href], input, select, textarea') ?? [])];
          const first = stops[0];
          const last = stops.at(-1);
          if (first === undefined || last === undefined) {
            event.preventDefault();

            return;
          }
          const at = document.activeElement;
          if (event.shiftKey && (at === first || !stops.includes(at as HTMLElement))) {
            event.preventDefault();
            last.focus();
          } else if (!event.shiftKey && (at === last || !stops.includes(at as HTMLElement))) {
            event.preventDefault();
            first.focus();
          }
        }}
      >
        <h2 id={title} className="section-title">
          {t('logout.question')}
        </h2>
        <p id={text}>{t('logout.lost', { count: waiting })}</p>
        <div className="dialog__actions">
          <Button data-safe onClick={onStay}>
            {t('logout.stay')}
          </Button>
          <Button variant="secondary" onClick={onLeave}>
            {t('logout.anyway')}
          </Button>
        </div>
      </div>
    </div>
  );
}
