import type { TFunction } from 'i18next';

import type { components } from '@/api/schema';

import type { FieldErrors } from './problems';

// The plan (FR-PLAN-01, FR-PLAN-03): what the form checks before anything is sent, in the onboarding and when the
// plan is changed in the settings. The server checks the same and has the last word (`app/problems.ts` says its
// codes at the fields).

export type PlanRequest = components['schemas']['PlanRequest'];
export type CurrentPlan = components['schemas']['CurrentPlan'];
export type GoalMode = PlanRequest['goalMode'];
export type TaperSpeed = PlanRequest['taperSpeed'];

/** `PlanRequest.startingBaseline`. */
export const BASELINE_MIN = 1;
export const BASELINE_MAX = 80;

/** What can be chosen in the onboarding and changed later: everything but the baseline. */
export interface PlanChoice {
  goalMode: GoalMode;
  target: string;
  taperSpeed: TaperSpeed;
  defaultProduct: PlanRequest['defaultProduct'];
}

/** The onboarding's form: the choice and the number of today. */
export interface PlanForm extends PlanChoice {
  baseline: string;
}

type T = TFunction<'translation'>;
type Checked = { request: PlanRequest } | { errors: FieldErrors };

const WHOLE = /^\d+$/;

/**
 * The target to send (0 when quitting: a target typed before is not sent), or the words for it. `baseline` is what
 * it must be below, `null` when that cannot be said (the number of today is not right yet, or the goal is kept).
 */
function checkTarget(choice: PlanChoice, baseline: number | null, t: T): { target: number } | { error: string } {
  if (choice.goalMode === 'quit') {
    return { target: 0 };
  }
  const text = choice.target.trim();
  const target = Number(text);
  if (text === '') {
    return { error: t('field.target.required') };
  }
  if (!WHOLE.test(text)) {
    return { error: t('field.target.wrong_type') };
  }
  if (target < 1) {
    return { error: t('field.target.too_low') };
  }
  if (baseline !== null && target >= baseline) {
    return { error: t('field.target.must_be_below_baseline') };
  }

  return { target };
}

/** The onboarding's request for the form, or the words for each field that is not right yet. */
export function checkPlan(form: PlanForm, t: T): Checked {
  const errors: FieldErrors = {};
  const baselineText = form.baseline.trim();
  const baseline = Number(baselineText);
  const baselineOk = WHOLE.test(baselineText) && baseline >= BASELINE_MIN && baseline <= BASELINE_MAX;
  if (baselineText === '') {
    errors.startingBaseline = t('field.startingBaseline.required');
  } else if (!baselineOk) {
    errors.startingBaseline = t('field.startingBaseline.out_of_range');
  }
  const target = checkTarget(form, baselineOk ? baseline : null, t);
  if ('error' in target) {
    errors.target = target.error;
  }

  if (Object.keys(errors).length > 0 || 'error' in target) {
    return { errors };
  }

  return {
    request: { startingBaseline: baseline, goalMode: form.goalMode, target: target.target, taperSpeed: form.taperSpeed, defaultProduct: form.defaultProduct },
  };
}

/** The choice as the plan has it: the target only for "Smoke less" (quitting asks for no number). */
export function choiceOf(plan: CurrentPlan): PlanChoice {
  return {
    goalMode: plan.goalMode,
    target: plan.goalMode === 'reduce' ? String(plan.target) : '',
    taperSpeed: plan.taperSpeed,
    defaultProduct: plan.defaultProduct,
  };
}

/**
 * A later change of the plan (`PUT /me/plan` after the onboarding), or the words for the target. The baseline is
 * left out: it follows the weekly update and the user cannot set it any more. `lastSessionBefore` is sent as the plan
 * has it, since a call that leaves it out takes it away. The target must be below the current baseline when the goal
 * or the target changes (the contract checks it only then): a baseline that fell below a kept target does not stop a
 * change of the pace or the product.
 */
export function checkPlanChange(choice: PlanChoice, plan: CurrentPlan, t: T): Checked {
  // Compared as a number: " 04 " is the target 4 kept, not a new one.
  const typed = choice.target.trim();
  const kept = choice.goalMode === plan.goalMode && (choice.goalMode === 'quit' || (WHOLE.test(typed) && Number(typed) === plan.target));
  const target = checkTarget(choice, kept ? null : plan.baseline, t);
  if ('error' in target) {
    return { errors: { target: target.error } };
  }
  const request: PlanRequest = { goalMode: choice.goalMode, target: target.target, taperSpeed: choice.taperSpeed, defaultProduct: choice.defaultProduct };
  if (plan.lastSessionBefore !== undefined) {
    request.lastSessionBefore = plan.lastSessionBefore;
  }

  return { request };
}

/** Whether two plans are the same choice (what the form shows): the baseline and the limit are not part of it. */
export function sameChoice(a: CurrentPlan, b: CurrentPlan): boolean {
  return a.goalMode === b.goalMode && a.target === b.target && a.taperSpeed === b.taperSpeed && a.defaultProduct === b.defaultProduct;
}

/** Whether a change would send the plan as it is. */
export function isUnchanged(request: PlanRequest, plan: CurrentPlan): boolean {
  return (
    request.goalMode === plan.goalMode &&
    request.target === plan.target &&
    request.taperSpeed === plan.taperSpeed &&
    request.defaultProduct === plan.defaultProduct
  );
}
