import { useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useNavigate } from 'react-router';

import { useAccount, useServices } from '@/app/context';
import { logOutHere } from '@/app/deviceMemory';
import { useBusy, useFocusFirstInvalid } from '@/app/hooks';
import { homeOf, useInvites } from '@/app/invite';
import { checkPlan, type PlanForm } from '@/app/plan';
import { explain, without, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, Note } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

import { PlanFields } from './plan/PlanFields';

// The onboarding (FR-PLAN-01, FR-PLAN-03): the plan, once, before anything else. The number of today is asked
// once and cannot be changed afterwards, so the form says so. Before "Start" a note says that the app gives no
// medical advice (LEG-04). `lastSessionBefore` is not asked yet (HLD §6.2).

const START: PlanForm = { baseline: '', goalMode: 'reduce', target: '', taperSpeed: 'normal', defaultProduct: 'cigarette' };

export function OnboardingScreen() {
  const { t } = useTranslation();
  const services = useServices();
  const { me, setMe } = useAccount();
  // The plan goes to this account only: not with the token of somebody who logged in in another tab meanwhile.
  const api = services.apiFor(me.id);
  const navigate = useNavigate();
  // An invite link that was opened before the plan existed is answered now, on the friends screen.
  const invites = useInvites();
  const [form, setForm] = useState<PlanForm>(START);
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [checked, setChecked] = useState(0);
  const formRef = useRef<HTMLFormElement>(null);
  const save = useBusy();
  useFocusFirstInvalid(formRef, checked);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const outcome = checkPlan(form, t);
    if ('errors' in outcome) {
      setFields(outcome.errors);
      setMessage(null);
      setChecked((count) => count + 1);

      return;
    }
    await save.run(async () => {
      setMessage(null);
      try {
        const me = await api.PUT('/me/plan', { body: outcome.request });
        setMe(me);
        await navigate(homeOf(invites), { replace: true });
      } catch (error) {
        const explained = explain(error, t, ['startingBaseline', 'target']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  return (
    <Page title={t('onboarding.title')}>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <form ref={formRef} className="form" noValidate aria-label={t('onboarding.title')} onSubmit={(event) => void submit(event)}>
        <p className="lead">{t('onboarding.intro')}</p>
        <TextField
          label={t('onboarding.baseline')}
          name="startingBaseline"
          inputMode="numeric"
          autoComplete="off"
          required
          hint={t('onboarding.baselineHint')}
          value={form.baseline}
          error={fields.startingBaseline}
          onChange={(event) => {
            const baseline = event.target.value;
            setForm((before) => ({ ...before, baseline }));
            setFields((errors) => without(errors, 'startingBaseline'));
          }}
        />
        <PlanFields
          value={form}
          errors={fields}
          onChange={(next) => {
            setForm((before) => ({ ...before, ...next }));
            if ('goalMode' in next || 'target' in next) {
              setFields((errors) => without(errors, 'target'));
            }
          }}
        />
        {/* LEG-04: said before the plan starts, so that it is read before "Start". */}
        <Note>
          <p>{t('onboarding.disclaimer')}</p>
        </Note>
        <Button type="submit" busy={save.busy}>
          {t('onboarding.submit')}
        </Button>
      </form>
      <Button
        variant="quiet"
        onClick={() => {
          // An account back in the onboarding (its plan gone) may have logged before: nothing of it stays here.
          void logOutHere(services, me.id);
        }}
      >
        {t('account.logOut')}
      </Button>
    </Page>
  );
}
