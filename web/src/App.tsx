import { useMemo, useState } from 'react';
import { BrowserRouter } from 'react-router';

import { AppShell } from '@/app/AppShell';
import { createServices } from '@/app/services';
import { languageOf } from '@/i18n';

/** The app as the browser starts it: its own address bar, the API of its own origin, the language of the browser. */
export function App() {
  const [services] = useState(() => createServices());
  const language = useMemo(() => languageOf(navigator.languages.length > 0 ? navigator.languages : [navigator.language]), []);

  return (
    <BrowserRouter>
      <AppShell services={services} language={language} />
    </BrowserRouter>
  );
}
