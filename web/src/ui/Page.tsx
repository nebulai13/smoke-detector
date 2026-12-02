import { useEffect, useRef, type ReactNode } from 'react';

import { DexPlaceholder } from './DexPlaceholder';

export interface PageProps {
  /** The one `h1` of the screen. */
  title: string;
  children?: ReactNode;
}

/**
 * The frame of every screen: a phone-width column with Dex and the one `h1`. The heading takes the focus when the
 * screen opens, so a screen reader starts there after a change of the route.
 */
export function Page({ title, children }: PageProps) {
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    if (document.activeElement === document.body || document.activeElement === null) {
      heading.current?.focus({ preventScroll: true });
    }
  }, [title]);

  return (
    <main className="page">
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
