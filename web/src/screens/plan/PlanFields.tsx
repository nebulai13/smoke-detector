import { useTranslation } from 'react-i18next';

import type { GoalMode, PlanChoice, TaperSpeed } from '@/app/plan';
import type { FieldErrors } from '@/app/problems';
import { PRODUCTS } from '@/app/products';
import { RadioGroup, SelectField } from '@/ui/Choice';
import { TextField } from '@/ui/TextField';

// The fields of the plan that the onboarding asks and the settings change (FR-PLAN-01, FR-PLAN-03): the goal, the
// target (only for "Smoke less"), the pace and the product. The number of today is not among them: the onboarding
// asks it once, and it cannot be changed afterwards. The checks are in `app/plan.ts`.

interface PlanFieldsProps {
  value: PlanChoice;
  /** The words of a check or of the server, per field. */
  errors: FieldErrors;
  /** A change of the user. After a change of the goal or the target, its error is for the form to clear. */
  onChange: (next: Partial<PlanChoice>) => void;
}

export function PlanFields({ value, errors, onChange }: PlanFieldsProps) {
  const { t } = useTranslation();
  const goals: { value: GoalMode; label: string }[] = [
    { value: 'reduce', label: t('onboarding.reduce') },
    { value: 'quit', label: t('onboarding.quit') },
  ];
  const paces: { value: TaperSpeed; label: string }[] = [
    { value: 'gentle', label: t('onboarding.gentle') },
    { value: 'normal', label: t('onboarding.normal') },
    { value: 'fast', label: t('onboarding.fast') },
  ];

  return (
    <>
      <RadioGroup
        legend={t('onboarding.goal')}
        name="goalMode"
        options={goals}
        value={value.goalMode}
        onChange={(goalMode) => {
          onChange({ goalMode });
        }}
      />
      {value.goalMode === 'reduce' ? (
        <TextField
          label={t('onboarding.target')}
          name="target"
          inputMode="numeric"
          autoComplete="off"
          required
          hint={t('onboarding.targetHint')}
          value={value.target}
          error={errors.target}
          onChange={(event) => {
            onChange({ target: event.target.value });
          }}
        />
      ) : null}
      <RadioGroup
        legend={t('onboarding.pace')}
        name="taperSpeed"
        options={paces}
        value={value.taperSpeed}
        onChange={(taperSpeed) => {
          onChange({ taperSpeed });
        }}
      />
      <SelectField
        label={t('onboarding.product')}
        name="defaultProduct"
        options={PRODUCTS.map((product) => ({ value: product, label: t(`product.${product}`) }))}
        value={value.defaultProduct}
        onChange={(defaultProduct) => {
          onChange({ defaultProduct });
        }}
      />
    </>
  );
}
