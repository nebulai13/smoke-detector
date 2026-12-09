import { forwardRef, type ButtonHTMLAttributes } from 'react';

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'quiet';
  /** While a request is on its way: disabled, and marked busy for screen readers. */
  busy?: boolean;
}

/** The ref is the `button` element: for a screen that has to give the focus to it (NFR-09). */
export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  { variant = 'primary', busy = false, disabled, className, type = 'button', ...button },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type}
      className={['button', `button--${variant}`, className].filter(Boolean).join(' ')}
      disabled={busy || disabled}
      aria-busy={busy || undefined}
      {...button}
    />
  );
});
