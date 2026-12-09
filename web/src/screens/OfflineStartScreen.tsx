import { useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useServices } from '@/app/context';
import { PRODUCTS } from '@/app/products';
import { LogbookUnavailable } from '@/app/services';
import type { ProductType } from '@/core/logging/logbook';
import { Button } from '@/ui/Button';
import { SelectField } from '@/ui/Choice';
import { Alert, LiveStatus } from '@/ui/Notice';
import { Page } from '@/ui/Page';

// Starting without a connection (FR-LOG-02, NFR-03; HLD §6.2 "Starting without a connection"; decided by the owner on
// 2026-12-08 in exactly this narrow form). The session could not be restored for lack of a connection, and the device
// remembers which account was last signed in here (`app/lastAccount.ts`). This screen offers one thing: to log a
// session for that account, and to undo a log made in this visit. "Try again" asks the server once more
// (`AppShell`); when that fails for lack of a connection again, the screen says so and stays, with its count.
//
// Nothing stored is shown, because whoever has the browser in hand need not be the account's owner: no name, no
// menu, no count of the day, no history, not how many logs waited before, and not the product the account logged
// last (it says what somebody smokes; decided after an audit on 2026-12-09). The first product of the contract is
// offered, and the others can be chosen; the choice is not remembered anywhere. The number shown counts only the logs of
// this visit, and Undo takes back only those. The logs go into that account's logbook and are not sent from here: the
// account's own app sends them once the server has confirmed the session for the same account. The words are in the
// browser's language: the account's is not known without a connection.

export interface OfflineStartScreenProps {
  /** The account last signed in on this device. Never shown. */
  accountId: string;
  /** "Try again": asks the server again. */
  retry: () => void;
  /** A retry is on its way. */
  retrying: boolean;
  /** The last retry failed for lack of a connection too. */
  stillOffline?: boolean;
}

export function OfflineStartScreen({ accountId, retry, retrying, stillOffline = false }: OfflineStartScreenProps) {
  const { t } = useTranslation();
  const { logbookFor } = useServices();
  // Never the product of the account: the first of the contract, until the user chooses another.
  const [product, setProduct] = useState<ProductType>(PRODUCTS[0] ?? 'cigarette');
  // The ids of the logs made in this visit, oldest first.
  const [logged, setLogged] = useState<string[]>([]);
  const [message, setMessage] = useState<string | null>(null);
  const logButton = useRef<HTMLButtonElement>(null);
  // One change of the logbook at a time: an Undo must know the log before it.
  const working = useRef(false);

  async function change(work: () => Promise<void>) {
    if (working.current) {
      return;
    }
    working.current = true;
    setMessage(null);
    try {
      await work();
    } catch (error) {
      // Not kept: the browser keeps no data (a private window), or refused to store this one.
      setMessage(error instanceof LogbookUnavailable || error instanceof DOMException ? t('dashboard.noStorage') : t('problem.unexpected'));
    } finally {
      working.current = false;
    }
  }

  function log() {
    void change(async () => {
      const made = await (await logbookFor(accountId)).log({ productType: product });
      setLogged((before) => [...before, made.id]);
    });
  }

  function undo() {
    const last = logged.at(-1);
    if (last === undefined) {
      return;
    }
    // The Undo button may go away: the keyboard goes on at the big button (NFR-09).
    logButton.current?.focus();
    void change(async () => {
      await (await logbookFor(accountId)).remove(last);
      setLogged((before) => before.filter((id) => id !== last));
    });
  }

  const count = logged.length;

  return (
    <Page title={t('offline.title')}>
      <p>{t('offline.about')}</p>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <SelectField
        label={t('offline.product')}
        options={PRODUCTS.map((value) => ({ value, label: t(`product.${value}`) }))}
        value={product}
        onChange={setProduct}
      />
      <Button ref={logButton} onClick={log}>
        {t('dashboard.log', { product: t(`product.${product}`) })}
      </Button>
      <LiveStatus>{count === 0 ? null : <p>{t('offline.logged', { count })}</p>}</LiveStatus>
      {count === 0 ? null : (
        <Button variant="secondary" onClick={undo}>
          {t('dashboard.undo')}
        </Button>
      )}
      <LiveStatus>{stillOffline && !retrying ? <p>{t('offline.stillOffline')}</p> : null}</LiveStatus>
      <Button variant="secondary" busy={retrying} onClick={retry}>
        {t('common.tryAgain')}
      </Button>
    </Page>
  );
}
