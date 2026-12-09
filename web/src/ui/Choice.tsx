import { useId, type Ref, type SelectHTMLAttributes } from 'react';

export interface RadioGroupProps<V extends string> {
  /** The question: the legend of the group, and its name. */
  legend: string;
  name: string;
  /** `hint`: what the option means, read out with it (`aria-describedby`) and shown under it. */
  options: readonly { value: V; label: string; hint?: string }[];
  /** `null`: none is chosen (a value this version does not know is not replaced by a guess). */
  value: V | null;
  onChange: (value: V) => void;
  /** Marks the group as invalid and is read out with it. */
  error?: string | undefined;
}

/**
 * One of a few: radios in a fieldset with the role `radiogroup`, each with its label as its name. With hints, the
 * options stand one under the other as cards; without, they are pills in a row.
 */
export function RadioGroup<V extends string>({ legend, name, options, value, onChange, error }: RadioGroupProps<V>) {
  const id = useId();
  const described = options.some((option) => option.hint !== undefined);

  return (
    <fieldset
      className={described ? 'choice choice--described' : 'choice'}
      role="radiogroup"
      aria-labelledby={`${id}-legend`}
      aria-invalid={error === undefined ? undefined : true}
      aria-describedby={error === undefined ? undefined : `${id}-error`}
    >
      <legend id={`${id}-legend`} className="field__label">
        {legend}
      </legend>
      <div className="choice__options">
        {options.map((option) => (
          <div key={option.value} className="choice__option">
            <input
              id={`${id}-${option.value}`}
              type="radio"
              className="choice__radio"
              name={name}
              value={option.value}
              checked={value === option.value}
              aria-describedby={option.hint === undefined ? undefined : `${id}-${option.value}-hint`}
              onChange={() => {
                onChange(option.value);
              }}
            />
            <label className="choice__label" htmlFor={`${id}-${option.value}`}>
              {option.label}
            </label>
            {/* Outside the label: read out once, as the description, not a second time in the name. */}
            {option.hint === undefined ? null : (
              <p id={`${id}-${option.value}-hint`} className="choice__hint">
                {option.hint}
              </p>
            )}
          </div>
        ))}
      </div>
      {error === undefined ? null : (
        <p id={`${id}-error`} className="field__error">
          {error}
        </p>
      )}
    </fieldset>
  );
}

export interface SelectFieldProps<V extends string> extends Omit<SelectHTMLAttributes<HTMLSelectElement>, 'id' | 'value' | 'onChange' | 'aria-invalid' | 'aria-describedby'> {
  label: string;
  options: readonly { value: V; label: string }[];
  value: V;
  onChange: (value: V) => void;
  /** Shown under the field and read out with it. An error takes its place. */
  hint?: string | undefined;
  /** Marks the field as invalid and is read out with it. */
  error?: string | undefined;
  /** The `select` element: for a screen that has to give the focus to it (NFR-09). */
  selectRef?: Ref<HTMLSelectElement>;
}

/** One of many: a native select with its label, a hint and an error, wired like a text field. */
export function SelectField<V extends string>({ label, options, value, onChange, hint, error, selectRef, ...select }: SelectFieldProps<V>) {
  const id = useId();
  const noteId = `${id}-note`;
  const note = error ?? hint;

  return (
    <div className="field">
      <label className="field__label" htmlFor={id}>
        {label}
      </label>
      <select
        ref={selectRef}
        id={id}
        className="field__input"
        value={value}
        aria-invalid={error === undefined ? undefined : true}
        aria-describedby={note === undefined ? undefined : noteId}
        onChange={(event) => {
          const chosen = options.find((option) => option.value === event.target.value);
          if (chosen !== undefined) {
            onChange(chosen.value);
          }
        }}
        {...select}
      >
        {options.map((option) => (
          <option key={option.value} value={option.value}>
            {option.label}
          </option>
        ))}
      </select>
      {note === undefined ? null : (
        <p id={noteId} className={error === undefined ? 'field__hint' : 'field__error'}>
          {note}
        </p>
      )}
    </div>
  );
}
