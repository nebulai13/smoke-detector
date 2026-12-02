import type { TFunction } from 'i18next';

import type { components } from '@/api/schema';

import type { FieldErrors } from './problems';

// The plan of the onboarding (FR-PLAN-01, FR-PLAN-03): what the form checks before anything is sent. The server
// checks the same and has the last word (`app/problems.ts` says its codes at the fields).

export type PlanRequest = components['schemas']['PlanRequest'];
export type GoalMode = PlanRequest['goalMode'];
export type TaperSpeed = PlanRequest['taperSpeed'];

/** `PlanRequest.startingBaseline`. */
export const BASELINE_MIN = 1;
export const BASELINE_MAX = 80;

export interface PlanForm {
  baseline: string;
  goalMode: GoalMode;
  target: string;
  taperSpeed: TaperSpeed;
  defaultProduct: PlanRequest['defaultProduct'];
}

const WHOLE = /^\d+$/;

/** The request for the form, or the words for each field that is not right yet. */
export function checkPlan(form: PlanForm, t: TFunction<'translation'>): { request: PlanRequest } | { errors: FieldErrors } {
  const errors: FieldErrors = {};
  const baselineText = form.baseline.trim();
  const baseline = Number(baselineText);
  const baselineOk = WHOLE.test(baselineText) && baseline >= BASELINE_MIN && baseline <= BASELINE_MAX;
  if (baselineText === '') {
    errors.startingBaseline = t('field.startingBaseline.required');
  } else if (!baselineOk) {
    errors.startingBaseline = t('field.startingBaseline.out_of_range');
  }

  // Quitting has no number to choose: a target typed before is not sent.
  let target = 0;
  if (form.goalMode === 'reduce') {
    const targetText = form.target.trim();
    target = Number(targetText);
    if (targetText === '') {
      errors.target = t('field.target.required');
    } else if (!WHOLE.test(targetText)) {
      errors.target = t('field.target.wrong_type');
    } else if (target < 1) {
      errors.target = t('field.target.too_low');
    } else if (baselineOk && target >= baseline) {
      errors.target = t('field.target.must_be_below_baseline');
    }
  }

  if (Object.keys(errors).length > 0) {
    return { errors };
  }

  return {
    request: { startingBaseline: baseline, goalMode: form.goalMode, target, taperSpeed: form.taperSpeed, defaultProduct: form.defaultProduct },
  };
}
