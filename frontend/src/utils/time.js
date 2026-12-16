export function localInput(date) {
  const value = new Date(date);
  return new Date(value.getTime() - value.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}
export function slot(start, end, now = Date.now()) {
  const from = new Date(start), to = new Date(end);
  if (!start || !end || !Number.isFinite(+from) || !Number.isFinite(+to)) throw new Error('Choose a start and end time.');
  if (+from < now) throw new Error('Start time must be in the future.');
  if (+to <= +from) throw new Error('End time must be after start time.');
  if (+to - +from > 7200000) throw new Error('A reservation can be at most two hours.');
  if (+from - now > 14 * 86400000) throw new Error('Choose a start within the next 14 days.');
  return { startTime: from.toISOString(), endTime: to.toISOString() };
}
export const when = value => value ? new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value)) : '—';
export const money = (amount, currency = 'TRY') => amount == null ? '—' : new Intl.NumberFormat('en', { style: 'currency', currency }).format(amount);
