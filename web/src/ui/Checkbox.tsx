import { forwardRef, useId, type InputHTMLAttributes, type ReactNode } from 'react';

export interface CheckboxProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'id' | 'type' | 'aria-invalid' | 'aria-describedby'> {
  /** The text the box agrees to: its accessible name. */
  label: ReactNode;
  error?: string | undefined;
}

/** A checkbox with its label as its name, and an error read out with it. */
export const Checkbox = forwardRef<HTMLInputElement, CheckboxProps>(function Checkbox({ label, error, ...input }, ref) {
  const id = useId();
  const errorId = `${id}-error`;

  return (
    <div className={error === undefined ? 'check' : 'check check--invalid'}>
      <input
        ref={ref}
        id={id}
        type="checkbox"
        className="check__box"
        aria-invalid={error === undefined ? undefined : true}
        aria-describedby={error === undefined ? undefined : errorId}
        {...input}
      />
      <label className="check__label" htmlFor={id}>
        {label}
      </label>
      {error === undefined ? null : (
        <p id={errorId} className="field__error check__error">
          {error}
        </p>
      )}
    </div>
  );
});
