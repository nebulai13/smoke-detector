import { createContext, useContext } from 'react';

import type { Services } from './services';

export const ServicesContext = createContext<Services | null>(null);

/** The services of the app shell. */
export function useServices(): Services {
  const services = useContext(ServicesContext);
  if (services === null) {
    throw new Error('useServices() needs the AppShell around it.');
  }

  return services;
}
