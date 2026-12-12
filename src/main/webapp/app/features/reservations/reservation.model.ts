import { SpaceType } from 'app/features/spaces/space.model';

export type ReservationStatus = 'PENDING' | 'CONFIRMED' | 'REJECTED' | 'CANCELLED' | 'COMPLETED';

export interface IReservation {
  id: number;
  spaceId: number;
  spaceCode: string;
  spaceName: string;
  spaceType: SpaceType;
  userId: number;
  userLogin: string;
  startTime: string;
  endTime: string;
  status: ReservationStatus;
  purpose: string;
  reviewReason?: string | null;
  reviewedBy?: string | null;
  reviewedAt?: string | null;
  cancellationReason?: string | null;
  cancelledBy?: string | null;
  cancelledAt?: string | null;
  createdDate?: string | null;
}

/**
 * Strictly scoped request payload for creating a reservation.
 * Owner, approver, and initial status are never editable by the client.
 */
export interface ICreateReservationRequest {
  spaceId: number;
  startTime: string;
  endTime: string;
  purpose: string;
}

export interface IReservationFilterParams {
  spaceId?: number | null;
  userId?: number | null;
  status?: ReservationStatus | '';
  from?: string;
  to?: string;
  page?: number;
  size?: number;
  sort?: string[];
}

export const RESERVATION_STATUS_OPTIONS: { value: ReservationStatus; label: string; badgeClass: string }[] = [
  { value: 'PENDING', label: 'Pendiente', badgeClass: 'bg-warning text-dark' },
  { value: 'CONFIRMED', label: 'Confirmada', badgeClass: 'bg-success' },
  { value: 'REJECTED', label: 'Rechazada', badgeClass: 'bg-danger' },
  { value: 'CANCELLED', label: 'Cancelada', badgeClass: 'bg-secondary' },
  { value: 'COMPLETED', label: 'Completada', badgeClass: 'bg-info text-dark' },
];

export function getReservationStatusMeta(status?: ReservationStatus): { label: string; badgeClass: string } {
  const found = RESERVATION_STATUS_OPTIONS.find(o => o.value === status);
  return found ? { label: found.label, badgeClass: found.badgeClass } : { label: status ?? '', badgeClass: 'bg-secondary' };
}
