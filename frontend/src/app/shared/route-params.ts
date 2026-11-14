import { numberAttribute } from '@angular/core';

// A URL parameter (they arrive as text) as a number, or undefined when it is missing or not a number
export function optionalNumber(value: unknown): number | undefined {
  const number = numberAttribute(value, NaN);
  return Number.isNaN(number) ? undefined : number;
}
