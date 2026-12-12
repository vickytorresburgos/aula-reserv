import { HttpErrorResponse } from '@angular/common/http';

const DOMAIN_ERROR_MESSAGES: Record<string, string> = {
  'space.code.exists': 'Ya existe un espacio registrado con ese código.',
  'space.capacity.invalid': 'La capacidad del espacio debe ser un número entero mayor o igual a 1.',
  'space.name.required': 'El nombre del espacio es obligatorio.',
  'space.location.required': 'La ubicación del espacio es obligatoria.',
  'space.type.required': 'Debe seleccionar un tipo de espacio válido.',
  'space.unavailable': 'El espacio no se encuentra disponible actualmente para reservas.',
  'space.professor.only': 'Este espacio está restringido únicamente a docentes y administradores.',
  'space.has.reservations': 'No se puede eliminar físicamente un espacio con historial de reservas. Cambie su estado a Inactivo.',
  'space.has.active.future.reservations':
    'No se puede desactivar o poner en mantenimiento un espacio mientras existan reservas futuras activas.',
  'space.not.found': 'El espacio solicitado no existe o no está disponible.',
  'reservation.overlap': 'Conflicto de disponibilidad: el espacio ya tiene una reserva confirmada en la franja seleccionada.',
  'reservation.user.overlap': 'Ya posee otra reserva confirmada que se superpone en ese mismo horario.',
  'reservation.limit.exceeded': 'Alcanzó el límite máximo de reservas futuras activas permitido para su rol.',
  'reservation.time.order.invalid': 'La hora de inicio debe ser anterior a la hora de finalización.',
  'reservation.time.in.past': 'No se pueden solicitar reservas en fechas u horarios pasados.',
  'reservation.time.granularity.invalid': 'Las reservas deben comenzar y finalizar en bloques exactos de 1 hora (:00).',
  'reservation.time.crosses.midnight': 'La reserva debe iniciar y finalizar dentro del mismo día calendario.',
  'reservation.time.outside.hours': 'El horario debe encontrarse dentro de la franja institucional permitida (08:00 a 21:00).',
  'reservation.advance.window.exceeded': 'La fecha seleccionada supera la antelación máxima permitida para su rol.',
  'reservation.purpose.invalid': 'El motivo de la reserva debe tener entre 5 y 250 caracteres.',
  'reservation.forbidden': 'No tiene permisos para acceder o modificar esta reserva.',
  'reservation.not.pending': 'La operación solo es válida para reservas en estado Pendiente.',
  'reservation.not.cancellable': 'La reserva ya se encuentra en un estado final y no puede cancelarse.',
  'reservation.already.started': 'No se puede modificar ni cancelar una reserva cuyo horario de inicio ya comenzó.',
  'reservation.review.reason.required': 'Debe ingresar un motivo de rechazo de al menos 10 caracteres.',
  'reservation.cancellation.reason.required': 'La cancelación administrativa requiere un motivo de al menos 10 caracteres.',
  'user.inactive': 'Su cuenta se encuentra inactiva y no puede realizar reservas.',
};

interface ProblemBody {
  errorKey?: string;
  detail?: string;
  title?: string;
}

/**
 * Translates backend RFC 7807 Problem Details and HTTP statuses (400, 403, 404, 409)
 * into clear, human-readable Spanish messages for AulaReserv UI components.
 */
export function resolveDomainErrorMessage(error: unknown, fallback = 'Ocurrió un error al procesar la solicitud.'): string {
  if (!(error instanceof HttpErrorResponse)) {
    return fallback;
  }

  const body = (error.error ?? {}) as ProblemBody;
  if (body.errorKey && DOMAIN_ERROR_MESSAGES[body.errorKey]) {
    return DOMAIN_ERROR_MESSAGES[body.errorKey];
  }

  switch (error.status) {
    case 0:
      return 'No se pudo conectar con el servidor. Verifique su conexión de red.';
    case 400:
      return body.detail ?? 'Los datos ingresados no son válidos. Revise los campos del formulario.';
    case 401:
      return 'Su sesión ha expirado. Vuelva a iniciar sesión.';
    case 403:
      return body.detail ?? 'No tiene autorización para realizar esta operación.';
    case 404:
      return body.detail ?? 'El recurso solicitado no fue encontrado.';
    case 409:
      return body.detail ?? 'Existe un conflicto con el estado actual del recurso o la disponibilidad.';
    default:
      return body.detail ?? fallback;
  }
}
