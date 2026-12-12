import { HttpErrorResponse } from '@angular/common/http';

import { resolveDomainErrorMessage } from './domain-error.util';

describe('resolveDomainErrorMessage', () => {
  it('should translate known domain errorKeys into user-friendly Spanish messages', () => {
    // Arrange & Act & Assert
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.overlap' } }))).toContain(
      'Conflicto de disponibilidad',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 403, error: { errorKey: 'space.professor.only' } }))).toContain(
      'docentes y administradores',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 400, error: { errorKey: 'space.capacity.invalid' } }))).toContain(
      'capacidad',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 409, error: { errorKey: 'space.unavailable' } }))).toContain(
      'no se encuentra disponible',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.limit.exceeded' } }))).toContain(
      'límite máximo',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.user.overlap' } }))).toContain(
      'otra reserva confirmada',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.already.started' } }))).toContain(
      'horario de inicio ya comenzó',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 400, error: { errorKey: 'reservation.time.in.past' } }))).toContain(
      'horarios pasados',
    );
    expect(
      resolveDomainErrorMessage(new HttpErrorResponse({ status: 400, error: { errorKey: 'reservation.advance.window.exceeded' } })),
    ).toContain('antelación máxima');
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.not.pending' } }))).toContain(
      'estado Pendiente',
    );
  });

  it('should fallback to detail or HTTP status messages when errorKey is absent or unknown', () => {
    // Arrange & Act & Assert
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 400, error: { detail: 'Detalle RFC 7807' } }))).toBe(
      'Detalle RFC 7807',
    );
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 400 }))).toContain('no son válidos');
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 403 }))).toContain('autorización');
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 404 }))).toContain('no fue encontrado');
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 409 }))).toContain('conflicto');
    expect(resolveDomainErrorMessage(new HttpErrorResponse({ status: 0 }))).toContain('conexión');
    expect(resolveDomainErrorMessage(new Error('boom'), 'Fallback')).toBe('Fallback');
  });
});
