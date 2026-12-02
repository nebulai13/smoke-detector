import type { ReactNode } from 'react';

/** Something went wrong: read out at once (`role="alert"`). Never red: see docs/BRAND.md. */
export function Alert({ children }: { children: ReactNode }) {
  return (
    <div role="alert" className="notice notice--alert">
      {children}
    </div>
  );
}

/** A neutral message, read out politely (`role="status"`). */
export function Status({ children }: { children: ReactNode }) {
  return (
    <div role="status" className="notice notice--status">
      {children}
    </div>
  );
}
