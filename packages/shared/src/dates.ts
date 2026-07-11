export function parseDateOnly(value: string): Date {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) {
    throw new Error(`Invalid date-only value: ${value}`);
  }
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const parsed = new Date(Date.UTC(year, month - 1, day));
  if (formatDateOnly(parsed) !== value) {
    throw new Error(`Invalid date-only value: ${value}`);
  }
  return parsed;
}

export function isValidDateOnly(value: string): boolean {
  try {
    parseDateOnly(value);
    return true;
  } catch {
    return false;
  }
}

export function formatDateOnly(value: Date): string {
  const utcYear = value.getUTCFullYear();
  if (utcYear < 100 || utcYear > 9999) {
    throw new Error("Date-only year must be between 0100 and 9999");
  }

  const year = String(utcYear).padStart(4, "0");
  const month = String(value.getUTCMonth() + 1).padStart(2, "0");
  const day = String(value.getUTCDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export function addDays(date: Date, days: number): Date {
  const next = new Date(date);
  next.setUTCDate(next.getUTCDate() + days);
  return next;
}

export function addMonths(date: Date, months: number): Date {
  const next = new Date(date);
  const originalDay = next.getUTCDate();
  next.setUTCDate(1);
  next.setUTCMonth(next.getUTCMonth() + months);
  const last = lastDayOfMonth(next.getUTCFullYear(), next.getUTCMonth());
  next.setUTCDate(Math.min(originalDay, last));
  return next;
}

export function lastDayOfMonth(year: number, zeroBasedMonth: number): number {
  return new Date(Date.UTC(year, zeroBasedMonth + 1, 0)).getUTCDate();
}

export function toMonthEnd(date: Date): Date {
  const next = new Date(date);
  next.setUTCDate(lastDayOfMonth(next.getUTCFullYear(), next.getUTCMonth()));
  return next;
}
