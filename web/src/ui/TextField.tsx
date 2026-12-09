import { forwardRef, useId, type InputHTMLAttributes } from 'react';

export interface TextFieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'id' | 'aria-invalid' | 'aria-describedby'> {
  label: string;
  /** Shown under the field and read out with it. An error takes its place. */
  hint?: string | undefined;
  /** Marks the field as invalid and is read out with it. */
  error?: string | undefined;
}

/** A text input with its label, a hint and an error, wired for screen readers (`aria-describedby`, `aria-invalid`). */
export const TextField = forwardRef<HTMLInputElement, TextFieldProps>(function TextField({ label, hint, error, className, ...input }, ref) {
  const id = useId();
  const noteId = `${id}-note`;
  const note = error ?? hint;

  return (
    <div className={['field', className].filter(Boolean).join(' ')}>
      <label className="field__label" htmlFor={id}>
        {label}
      </label>
      <input
        ref={ref}
        id={id}
        className="field__input"
        aria-invalid={error === undefined ? undefined : true}
        aria-describedby={note === undefined ? undefined : noteId}
        {...input}
      />
      {note === undefined ? null : (
        <p id={noteId} className={error === undefined ? 'field__hint' : 'field__error'}>
          {note}
        </p>
      )}
    </div>
  );
});
