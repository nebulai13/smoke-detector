import type { ProductType } from '@/core/logging/logbook';

/** Every product of the contract (`ProductType`), in the order the contract names them. */
export const PRODUCTS: readonly ProductType[] = ['cigarette', 'rolled', 'cigar', 'pipe', 'shisha', 'vape', 'heated_tobacco', 'other'];

const isProduct = (value: string | null): value is ProductType => PRODUCTS.some((product) => product === value);

/** Per account: on a shared computer the product of one account is not the next one's. */
const keyFor = (userId: string): string => `smoke-detector.last-product.${userId}`;

/** The product this account logged last on this device, if any. */
export function lastProduct(userId: string): ProductType | null {
  try {
    const stored = localStorage.getItem(keyFor(userId));

    return isProduct(stored) ? stored : null;
  } catch {
    return null;
  }
}

export function rememberProduct(userId: string, product: ProductType): void {
  try {
    localStorage.setItem(keyFor(userId), product);
  } catch {
    // Without storage the big button is the plan's product again next time.
  }
}

/** Forgets the product this account logged last on this device (at logout, through `forgetAccountOnDevice`). */
export function forgetProduct(userId: string): void {
  try {
    localStorage.removeItem(keyFor(userId));
  } catch {
    // Storage that cannot be reached holds nothing to remove.
  }
}
