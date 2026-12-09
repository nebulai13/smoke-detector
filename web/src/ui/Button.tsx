import type { ButtonHTMLAttributes } from 'react';

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'quiet';
  /** While a request is on its way: disabled, and marked busy for screen readers. */
  busy?: boolean;
}

export function Button({ variant = 'primary', busy = false, disabled, className, type = 'button', ...button }: ButtonProps) {
  return (
    <button
      type={type}
      className={['button', `button--${variant}`, className].filter(Boolean).join(' ')}
      disabled={busy || disabled}
      aria-busy={busy || undefined}
      {...button}
    />
  );
}
