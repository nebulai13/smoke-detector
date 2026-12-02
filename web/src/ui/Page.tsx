import { useEffect, useRef, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';

import { DexPlaceholder } from './DexPlaceholder';
import { Status } from './Notice';

export interface PageProps {
  /** The one `h1` of the screen, and the first part of the title of the document. */
  title: string;
  /**
   * Another state of the same screen (the form replaced by "done", say): when it changes, the heading takes the
   * focus again, as when the screen opened. The button that had it is gone with the form.
   */
  view?: string;
  children?: ReactNode;
}

/**
 * The frame of every screen: a phone-width column with Dex and the one `h1` (NFR-09).
 *
 * - The document is titled "<heading> · Smoke Detector", so that a tab, the history and a screen reader name the
 *   screen.
 * - The heading takes the focus when the screen opens (also after a change of the route, when the focus was on a
 *   link of the screen before, which is gone now), so that a screen reader starts there. It does not when
 *   something in the screen has the focus already: an alert that opened with it takes the focus itself.
 */
export function Page({ title, view, children }: PageProps) {
  const { t } = useTranslation();
  const frame = useRef<HTMLElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const appName = t('app.name');

  useEffect(() => {
    document.title = title === appName ? appName : `${title} · ${appName}`;
  }, [title, appName]);

  useEffect(() => {
    const focused = document.activeElement;
    if (focused === null || focused === document.body || !(frame.current?.contains(focused) ?? false)) {
      heading.current?.focus({ preventScroll: true });
    }
  }, [title, view]);

  return (
    <main ref={frame} className="page">
      <div className="page__card">
        <header className="page__header">
          <DexPlaceholder />
          <h1 ref={heading} tabIndex={-1} className="page__title">
            {title}
          </h1>
        </header>
        {children}
      </div>
    </main>
  );
}

/** A whole screen that only says it is loading (before the screen it waits for can show anything). */
export function LoadingPage({ text }: { text: string }) {
  return (
    <main className="page page--loading">
      <Status>
        <p>{text}</p>
      </Status>
    </main>
  );
}
