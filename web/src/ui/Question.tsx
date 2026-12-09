import { useEffect, useId, useLayoutEffect, useRef, type RefObject } from 'react';
import { createPortal } from 'react-dom';

import { Button } from './Button';

// A question that has to be answered before anything else happens: a modal `alertdialog` (NFR-09).
//
// It is rendered at the end of `document.body` (a portal), and while it is open everything else in the body (the
// root of the app) is `inert`: out of reach for the mouse, the keyboard and a screen reader. That is undone when it
// closes, also when it goes away with the screen. The safe answer has the focus when it opens. While it is open the
// document listens to the keyboard, so that this holds wherever the focus is (also after a click beside it):
// Escape gives the safe answer, and Tab and Shift+Tab go round the buttons of the question, never out to the page.
//
// After the safe answer (or Escape) the focus goes back to the button that asked (`returnTo`; without it, to what
// had the focus when the question opened), once the page is not inert any more. Where it goes after the other
// answer is the screen's business.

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
  /** The button that asked: it gets the focus back after the safe answer. */
  returnTo?: RefObject<HTMLElement | null>;
}

const STOPS = 'button:not([disabled]), [href], input, select, textarea';

export function Question({ title, text, safe, act, onSafe, onAct, returnTo }: QuestionProps) {
  const titleId = useId();
  const textId = useId();
  const backdrop = useRef<HTMLDivElement>(null);
  const box = useRef<HTMLDivElement>(null);
  // Set by the safe answer: the focus goes back once the question has closed.
  const giveBack = useRef(false);
  // What had the focus when it opened (kept through the second effect of React's strict mode).
  const openedFrom = useRef<HTMLElement | null>(null);
  const latest = useRef({ onSafe, returnTo });
  latest.current = { onSafe, returnTo };

  function answerSafe() {
    giveBack.current = true;
    latest.current.onSafe();
  }

  // Everything else in the body is inert while the question is open; the focus goes back after it closed.
  useLayoutEffect(() => {
    const active = document.activeElement;
    if (openedFrom.current === null && active instanceof HTMLElement && active !== document.body) {
      openedFrom.current = active;
    }
    const made: Element[] = [];
    for (const element of Array.from(document.body.children)) {
      if (element !== backdrop.current && !element.hasAttribute('inert')) {
        element.setAttribute('inert', '');
        made.push(element);
      }
    }
    box.current?.querySelector<HTMLButtonElement>('[data-safe]')?.focus();

    return () => {
      for (const element of made) {
        element.removeAttribute('inert');
      }
      if (giveBack.current) {
        giveBack.current = false;
        const target = latest.current.returnTo?.current ?? openedFrom.current;
        if (target?.isConnected === true) {
          target.focus();
        }
      }
    };
  }, []);

  // The keyboard, wherever the focus is.
  useEffect(() => {
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        event.preventDefault();
        giveBack.current = true;
        latest.current.onSafe();

        return;
      }
      if (event.key !== 'Tab') {
        return;
      }
      event.preventDefault();
      const stops = [...(box.current?.querySelectorAll<HTMLElement>(STOPS) ?? [])];
      const first = stops[0];
      const last = stops.at(-1);
      if (first === undefined || last === undefined) {
        return;
      }
      const at = stops.indexOf(document.activeElement as HTMLElement);
      if (event.shiftKey) {
        (at <= 0 ? last : (stops[at - 1] ?? last)).focus();
      } else {
        (at === -1 || at === stops.length - 1 ? first : (stops[at + 1] ?? first)).focus();
      }
    }
    document.addEventListener('keydown', onKeyDown);

    return () => {
      document.removeEventListener('keydown', onKeyDown);
    };
  }, []);

  return createPortal(
    <div ref={backdrop} className="dialog-backdrop">
      <div ref={box} className="dialog" role="alertdialog" aria-modal="true" aria-labelledby={titleId} aria-describedby={textId}>
        <h2 id={titleId} className="section-title">
          {title}
        </h2>
        <p id={textId}>{text}</p>
        <div className="dialog__actions">
          <Button data-safe onClick={answerSafe}>
            {safe}
          </Button>
          <Button variant="secondary" onClick={onAct}>
            {act}
          </Button>
        </div>
      </div>
    </div>,
    document.body,
  );
}
