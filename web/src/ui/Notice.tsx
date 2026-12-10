import { useEffect, useRef, type ReactNode } from 'react';

/**
 * Something went wrong: read out at once (`role="alert"`). Never red: see docs/BRAND.md.
 *
 * It takes the focus when it appears and when its words change (NFR-09): the button that sent the request was
 * disabled while the answer was on its way, and a disabled button loses the focus, so without this the keyboard
 * would start again at the top of the page. A problem of a field is different: the screen moves the focus to that
 * field afterwards (`useFocusFirstInvalid`, which runs after this, as the effects of a parent run after those of
 * its children).
 *
 * `takesFocus={false}` for a problem that is not the answer to something the user did, such as a screen that could
 * not load what it needs: the focus stays where the screen put it (its heading), and the alert is read out all the
 * same.
 */
export function Alert({ children, takesFocus = true }: { children: ReactNode; takesFocus?: boolean }) {
  const box = useRef<HTMLDivElement>(null);
  const focusedFor = useRef<string | null>(null);

  // No dependencies: it runs after every render, but moves the focus only when the words are new. Typing into a
  // field renders the screen again and must not take the focus away from the field.
  useEffect(() => {
    const words = box.current?.textContent ?? '';
    if (takesFocus && words !== focusedFor.current) {
      focusedFor.current = words;
      box.current?.focus();
    }
  });

  return (
    <div ref={box} role="alert" tabIndex={-1} className="notice notice--alert">
      {children}
    </div>
  );
}

/** A neutral message that is there from the start (such as "Loading…"), read out politely (`role="status"`). */
export function Status({ children }: { children: ReactNode }) {
  return (
    <div role="status" className="notice notice--status">
      {children}
    </div>
  );
}

/**
 * Something the page always says, beside its content (`role="note"`), such as the health disclaimer of the
 * onboarding (LEG-04). Not live: it is in the page from the start and read in its place. Neutral, like a status.
 */
export function Note({ children }: { children: ReactNode }) {
  return (
    <div role="note" className="notice notice--status">
      {children}
    </div>
  );
}

/**
 * A neutral message that appears after something the user did ("a mail is on its way").
 *
 * A live region is read out when what is in it changes, not when it is put into the page together with its words:
 * several screen readers (VoiceOver above all) miss a `role="status"` that arrives already filled. So this element
 * is in the page from the start, empty, with `aria-live="polite"`, and only its content changes. It gets the role
 * `status` (which means the same to a screen reader) only together with its words, so that an empty region is not
 * found as a status. Render it where the screen renders it before the message exists, with `null` as long as
 * there is nothing to say. `label` names the region while it has something to say; `className` adds a look of its
 * own to the message (not to the empty region).
 */
export function LiveStatus({ children, label, className }: { children: ReactNode; label?: string; className?: string }) {
  const shown = children !== null && children !== undefined && children !== false;
  const look = shown ? ['live notice notice--status', className].filter(Boolean).join(' ') : 'live';

  return (
    <div
      aria-live="polite"
      aria-atomic="true"
      role={shown ? 'status' : undefined}
      aria-label={shown ? label : undefined}
      className={look}
    >
      {shown ? children : null}
    </div>
  );
}
