import dayjs from 'dayjs/esm';
import timezone from 'dayjs/esm/plugin/timezone';
import utc from 'dayjs/esm/plugin/utc';

dayjs.extend(utc);
dayjs.extend(timezone);

export const INSTITUTIONAL_TIMEZONE = 'America/Argentina/Buenos_Aires';

/**
 * Converts a UTC ISO-8601 Instant string from the backend into a formatted local/institutional datetime string.
 */
export function formatUtcInstantToZone(
  utcIso: string | null | undefined,
  timeZone: string = INSTITUTIONAL_TIMEZONE,
  pattern = 'YYYY-MM-DD HH:mm',
): string {
  if (!utcIso) {
    return '';
  }
  return dayjs.utc(utcIso).tz(timeZone).format(pattern);
}

/**
 * Converts a local institutional calendar date (YYYY-MM-DD) and exact hour (0-23) into a UTC ISO-8601 Instant string
 * suitable for sending to the Spring Boot backend.
 */
export function toUtcInstantIso(dateStr: string, hour: number, timeZone: string = INSTITUTIONAL_TIMEZONE): string {
  const paddedHour = String(hour).padStart(2, '0');
  return dayjs.tz(`${dateStr} ${paddedHour}:00:00`, 'YYYY-MM-DD HH:mm:ss', timeZone).utc().toISOString();
}
