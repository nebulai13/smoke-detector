import { useId, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { PRODUCTS } from '@/app/products';
import type { ProductType } from '@/core/logging/logbook';
import { Button } from '@/ui/Button';

// One click to log (FR-LOG-01): the big button logs the product used last, every other product is two clicks
// away behind "Something else".

export function LogButtons({ product, onLog }: { product: ProductType; onLog: (product: ProductType) => void }) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const panel = useId();

  return (
    <div className="logging">
      <Button
        className="log-button"
        onClick={() => {
          onLog(product);
        }}
      >
        {t('dashboard.log', { product: t(`product.${product}`) })}
      </Button>
      <Button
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
          ? PRODUCTS.filter((other) => other !== product).map((other) => (
              <Button
                key={other}
                variant="secondary"
                onClick={() => {
                  setOpen(false);
                  onLog(other);
                }}
              >
                {t('dashboard.log', { product: t(`product.${other}`) })}
              </Button>
            ))
          : null}
      </div>
    </div>
  );
}
