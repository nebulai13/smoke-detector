import { useId, useRef, useState, type RefObject } from 'react';
import { useTranslation } from 'react-i18next';

import { PRODUCTS } from '@/app/products';
import type { ProductType } from '@/core/logging/logbook';
import { Button } from '@/ui/Button';

// One click to log (FR-LOG-01): the big button logs the product used last, every other product is two clicks
// away behind "Something else".
//
// The keyboard (NFR-09): Escape closes the list and gives the focus back to "Something else"; after a product of
// the list is chosen, the big button (now with that product) has the focus, as the chosen button is gone.

interface LogButtonsProps {
  product: ProductType;
  onLog: (product: ProductType) => void;
  /** The big "+1" button, for the screen to give the focus to. */
  logButton: RefObject<HTMLButtonElement>;
  /** No logging (while a logout is under way). */
  disabled?: boolean;
}

export function LogButtons({ product, onLog, logButton, disabled = false }: LogButtonsProps) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const panel = useId();
  const other = useRef<HTMLButtonElement>(null);

  return (
    <div
      className="logging"
      onKeyDown={(event) => {
        if (event.key === 'Escape' && open) {
          event.preventDefault();
          setOpen(false);
          other.current?.focus();
        }
      }}
    >
      <Button
        ref={logButton}
        className="log-button"
        disabled={disabled}
        onClick={() => {
          onLog(product);
        }}
      >
        {t('dashboard.log', { product: t(`product.${product}`) })}
      </Button>
      <Button
        ref={other}
        variant="secondary"
        aria-expanded={open}
        aria-controls={panel}
        onClick={() => {
          setOpen((before) => !before);
        }}
      >
        {t('dashboard.other')}
      </Button>
      <div id={panel} className="products">
        {open
          ? PRODUCTS.filter((candidate) => candidate !== product).map((candidate) => (
              <Button
                key={candidate}
                variant="secondary"
                disabled={disabled}
                onClick={() => {
                  setOpen(false);
                  onLog(candidate);
                  logButton.current?.focus();
                }}
              >
                {t('dashboard.log', { product: t(`product.${candidate}`) })}
              </Button>
            ))
          : null}
      </div>
    </div>
  );
}
