import { forwardRef, useId, type InputHTMLAttributes, type ReactNode } from 'react';

export interface CheckboxProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'id' | 'type' | 'aria-invalid' | 'aria-describedby'> {
  /** The text the box agrees to: its accessible name. */
  label: ReactNode;
  /** Shown under the box and read out with it (`aria-describedby`): what the choice means. */
  hint?: string | undefined;
  error?: string | undefined;
}

/** A checkbox with its label as its name, and a hint and an error read out with it. */
export const Checkbox = forwardRef<HTMLInputElement, CheckboxProps>(function Checkbox({ label, hint, error, ...input }, ref) {
  const id = useId();
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  // Both are read out when both are there: unlike a text field, the hint of a box says what ticking it means, which
  // stays true while the box is invalid.
  const described = [hint === undefined ? null : hintId, error === undefined ? null : errorId].filter((part) => part !== null).join(' ');

  return (
    <div className={error === undefined ? 'check' : 'check check--invalid'}>
      <input
        ref={ref}
        id={id}
        type="checkbox"
        className="check__box"
        aria-invalid={error === undefined ? undefined : true}
        aria-describedby={described === '' ? undefined : described}
        {...input}
      />
      <label className="check__label" htmlFor={id}>
        {label}
      </label>
      {/* Outside the label: read out once, as the description, not a second time in the name. */}
      {hint === undefined ? null : (
        <p id={hintId} className="field__hint check__hint">
          {hint}
        </p>
      )}
      {error === undefined ? null : (
        <p id={errorId} className="field__error check__error">
          {error}
        </p>
      )}
    </div>
  );
});
