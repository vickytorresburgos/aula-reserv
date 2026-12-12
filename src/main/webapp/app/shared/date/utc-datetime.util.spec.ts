import { INSTITUTIONAL_TIMEZONE, formatUtcInstantToZone, toUtcInstantIso } from './utc-datetime.util';

describe('UTC / Local DateTime Conversion Utility', () => {
  it('should convert a UTC ISO Instant to institutional Argentina time (UTC-3)', () => {
    expect(formatUtcInstantToZone('2026-12-11T13:00:00Z', INSTITUTIONAL_TIMEZONE)).toBe('2026-12-11 10:00');
    expect(formatUtcInstantToZone('2026-12-12T00:00:00Z', INSTITUTIONAL_TIMEZONE)).toBe('2026-12-11 21:00');
  });

  it('should return empty string for null or undefined inputs', () => {
    expect(formatUtcInstantToZone(null)).toBe('');
    expect(formatUtcInstantToZone(undefined)).toBe('');
  });

  it('should convert local institutional date and hourly block into exact UTC ISO Instant', () => {
    expect(toUtcInstantIso('2026-12-11', 8, INSTITUTIONAL_TIMEZONE)).toBe('2026-12-11T11:00:00.000Z');
    expect(toUtcInstantIso('2026-12-11', 21, INSTITUTIONAL_TIMEZONE)).toBe('2026-12-12T00:00:00.000Z');
  });
});
