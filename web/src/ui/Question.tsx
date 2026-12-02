import { useEffect, useId, useRef } from 'react';

import { Button } from './Button';

// A question that has to be answered before anything else happens: a modal `alertdialog` (NFR-09). The safe answer
// has the focus when it opens; Escape gives it too, wherever the focus is in the question. Tab and Shift+Tab go
// round the buttons of the question and never out to the page behind it.
//
// Where the focus goes after an answer is the screen's business (back to the button that asked, or somewhere else
// when that button is gone).

export interface QuestionProps {
  /** The question itself: the name of the dialog. */
  title: string;
  /** What the answer means: the description of the dialog. */
  text: string;
  /** The answer that changes nothing. */
  safe: string;
  /** The answer that does it. */
  act: string;
  onSafe: () => void;
  onAct: () => void;
}

export function Question({ title, text, safe, act, onSafe, onAct }: QuestionProps) {
  const titleId = useId();
  const textId = useId();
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
        aria-labelledby={titleId}
        aria-describedby={textId}
        onKeyDown={(event) => {
          if (event.key === 'Escape') {
            event.preventDefault();
            onSafe();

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
        <h2 id={titleId} className="section-title">
          {title}
        </h2>
        <p id={textId}>{text}</p>
        <div className="dialog__actions">
          <Button data-safe onClick={onSafe}>
            {safe}
          </Button>
          <Button variant="secondary" onClick={onAct}>
            {act}
          </Button>
        </div>
      </div>
    </div>
  );
}
