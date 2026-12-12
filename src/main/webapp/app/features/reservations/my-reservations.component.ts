import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';

import SharedModule from 'app/shared/shared.module';
import { NetworkStatusService } from 'app/core/pwa/network-status.service';
import { INSTITUTIONAL_TIMEZONE, formatUtcInstantToZone } from 'app/shared/date/utc-datetime.util';
import { resolveDomainErrorMessage } from 'app/shared/error/domain-error.util';
import { getSpaceTypeLabel } from 'app/features/spaces/space.model';
import { IReservation, RESERVATION_STATUS_OPTIONS, ReservationStatus, getReservationStatusMeta } from './reservation.model';
import { ReservationService } from './reservation.service';

@Component({
  selector: 'jhi-my-reservations',
  templateUrl: './my-reservations.component.html',
  imports: [SharedModule, FormsModule, RouterModule],
})
export default class MyReservationsComponent implements OnInit {
  readonly statusOptions = RESERVATION_STATUS_OPTIONS;

  reservations = signal<IReservation[]>([]);
  loading = signal(false);
  errorMessage = signal<string | null>(null);
  successMessage = signal<string | null>(null);
  statusFilter = signal<ReservationStatus | ''>('');
  confirmCancelId = signal<number | null>(null);
  processingId = signal<number | null>(null);
  isOffline = inject(NetworkStatusService).isOffline;

  private readonly reservationService = inject(ReservationService);

  ngOnInit(): void {
    this.loadReservations();
  }

  loadReservations(): void {
    if (this.isOffline()) {
      this.loading.set(false);
      this.errorMessage.set('Sin conexión: las reservas personales requieren conexión activa con el servidor.');
      return;
    }
    this.loading.set(true);
    this.errorMessage.set(null);
    this.reservationService
      .queryMy({
        status: this.statusFilter(),
        size: 50,
        sort: ['startTime,desc'],
      })
      .subscribe({
        next: res => {
          this.reservations.set(res.body ?? []);
          this.loading.set(false);
        },
        error: err => {
          this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudieron cargar sus reservas.'));
          this.loading.set(false);
        },
      });
  }

  onStatusFilterChange(status: ReservationStatus | ''): void {
    this.statusFilter.set(status);
    this.loadReservations();
  }

  canCancel(reservation: IReservation): boolean {
    if (reservation.status !== 'PENDING' && reservation.status !== 'CONFIRMED') {
      return false;
    }
    return new Date(reservation.startTime).getTime() > Date.now();
  }

  requestCancel(id: number): void {
    this.confirmCancelId.set(id);
    this.errorMessage.set(null);
    this.successMessage.set(null);
  }

  dismissCancel(): void {
    this.confirmCancelId.set(null);
  }

  confirmCancel(id: number): void {
    if (this.isOffline()) {
      this.errorMessage.set('Sin conexión: no es posible cancelar reservas hasta recuperar la conectividad.');
      return;
    }
    this.processingId.set(id);
    this.errorMessage.set(null);
    this.successMessage.set(null);
    this.reservationService.cancel(id).subscribe({
      next: updated => {
        this.processingId.set(null);
        this.confirmCancelId.set(null);
        this.successMessage.set(`Reserva #${updated.id} cancelada correctamente.`);
        this.loadReservations();
      },
      error: err => {
        this.processingId.set(null);
        this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudo cancelar la reserva.'));
      },
    });
  }

  formatDateTime(utcIso: string): string {
    return formatUtcInstantToZone(utcIso, INSTITUTIONAL_TIMEZONE, 'DD/MM/YYYY HH:mm');
  }

  formatTime(utcIso: string): string {
    return formatUtcInstantToZone(utcIso, INSTITUTIONAL_TIMEZONE, 'HH:mm');
  }

  statusMeta(status: ReservationStatus): { label: string; badgeClass: string } {
    return getReservationStatusMeta(status);
  }

  spaceTypeLabel(type: IReservation['spaceType']): string {
    return getSpaceTypeLabel(type);
  }
}
