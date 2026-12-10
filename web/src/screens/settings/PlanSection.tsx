import { useId, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { dayMonthAndYear } from '@/app/dates';
import { useBusy, useFocusFirstInvalid, useFocusWhenFree } from '@/app/hooks';
import { checkPlanChange, choiceOf, isUnchanged, sameChoice, type CurrentPlan, type PlanChoice } from '@/app/plan';
import { explain, without, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';

import { PlanFields } from '../plan/PlanFields';

// The plan after the onboarding (FR-PLAN-01, FR-PLAN-03; HLD §6.2 "The settings screen"): the goal, the target, the
// pace and the product, with the fields and checks of the onboarding. The baseline is shown, not asked: it follows
// the weekly update, and the user cannot set it any more. "Save the plan" sends `PUT /me/plan` without
// `startingBaseline` and with `lastSessionBefore` as the plan has it (leaving it out would take it away). The screen
// then shows the account the server answered with, and the account goes to the whole app through `setMe`, so that
// the dashboard shows the limit of the new plan. Nothing the user reached is reset by a change.

type Said = 'saved' | 'unchanged' | null;

export function PlanSection({ plan }: { plan: CurrentPlan }) {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me, setMe } = useAccount();
  const heading = useId();
  const [draft, setDraft] = useState<PlanChoice>(() => choiceOf(plan));
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [said, setSaid] = useState<Said>(null);
  const [checked, setChecked] = useState(0);
  // The plan the form was filled from. When the account's plan becomes another choice underneath (saved on another
  // device, and brought by another answer such as the profile's), the form shows that one: saving the old values
  // would undo the other change without a word. A new plan with the same choice (only the baseline or the limit
  // moved) keeps what the user is typing.
  const [shown, setShown] = useState<CurrentPlan>(plan);
  if (plan !== shown) {
    setShown(plan);
    if (!sameChoice(plan, shown)) {
      setDraft(choiceOf(plan));
      setFields({});
      setSaid(null);
    }
  }
  const form = useRef<HTMLFormElement>(null);
  const saveButton = useRef<HTMLButtonElement>(null);
  const saving = useBusy();
  // As in the profile: the disabled button gets the focus back after a success, the alert or the field after a problem.
  const focusWhenFree = useFocusWhenFree(saving.busy);
  useFocusFirstInvalid(form, checked);

  const baseline = new Intl.NumberFormat(me.locale, { maximumFractionDigits: 1 }).format(plan.baseline);

  function change(next: Partial<PlanChoice>) {
    setDraft((before) => ({ ...before, ...next }));
    if ('goalMode' in next || 'target' in next) {
      setFields((errors) => without(errors, 'target'));
    }
    setSaid(null);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    await saving.run(async () => {
      setSaid(null);
      setMessage(null);
      const outcome = checkPlanChange(draft, plan, t);
      if ('errors' in outcome) {
        setFields(outcome.errors);
        setChecked((count) => count + 1);

        return;
      }
      if (isUnchanged(outcome.request, plan)) {
        setFields({});
        setSaid('unchanged');
        focusWhenFree(saveButton.current);

        return;
      }
      try {
        const answer = await apiFor(me.id).PUT('/me/plan', { body: outcome.request });
        setFields({});
        if (answer.plan !== undefined) {
          setDraft(choiceOf(answer.plan));
          // This part's own change: it is no change underneath, and "Plan saved." stays.
          setShown(answer.plan);
        }
        setSaid('saved');
        focusWhenFree(saveButton.current);
        setMe(answer);
      } catch (error) {
        const explained = explain(error, t, ['target']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  return (
    <section className="panel settings-part" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('settings.plan.title')}
      </h2>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <p>{t('settings.plan.baseline', { baseline })}</p>
      <p>{t('settings.plan.limit', { limit: plan.dailyLimit })}</p>
      {plan.pendingFrom === undefined ? null : <p>{t('settings.plan.pending', { date: dayMonthAndYear(plan.pendingFrom, me.locale) })}</p>}
      <form ref={form} className="settings-form" noValidate onSubmit={(event) => void submit(event)}>
        <PlanFields value={draft} errors={fields} onChange={change} />
        {/* In the page from the start, so that "Plan saved." is read out when it appears. */}
        <LiveStatus>{said === null ? null : <p>{t(said === 'saved' ? 'settings.plan.saved' : 'settings.plan.unchanged')}</p>}</LiveStatus>
        <Button ref={saveButton} type="submit" busy={saving.busy}>
          {t('settings.plan.save')}
        </Button>
      </form>
    </section>
  );
}
