import { Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';

import SharedModule from 'app/shared/shared.module';
import { NetworkStatusService } from 'app/core/pwa/network-status.service';
import { INSTITUTIONAL_TIMEZONE, formatUtcInstantToZone } from 'app/shared/date/utc-datetime.util';
import { resolveDomainErrorMessage } from 'app/shared/error/domain-error.util';
import {
  IReservation,
  RESERVATION_STATUS_OPTIONS,
  ReservationStatus,
  getReservationStatusMeta,
} from 'app/features/reservations/reservation.model';
import { ReservationService } from 'app/features/reservations/reservation.service';

@Component({
  selector: 'jhi-admin-reservations',
  templateUrl: './admin-reservations.component.html',
  imports: [SharedModule, FormsModule, ReactiveFormsModule],
})
export default class AdminReservationsComponent implements OnInit {
  readonly statusOptions = RESERVATION_STATUS_OPTIONS;

  reservations = signal<IReservation[]>([]);
  loading = signal(false);
  statusFilter = signal<ReservationStatus | ''>('PENDING');
  processingId = signal<number | null>(null);

  activeReasonAction = signal<{ id: number; type: 'REJECT' | 'CANCEL' } | null>(null);
  successMessage = signal<string | null>(null);
  errorMessage = signal<string | null>(null);
  isOffline = inject(NetworkStatusService).isOffline;

  reasonForm = inject(FormBuilder).group({
    reason: ['', [Validators.required, Validators.minLength(10), Validators.maxLength(250)]],
  });

  private readonly reservationService = inject(ReservationService);

  ngOnInit(): void {
    this.loadReservations();
  }

  loadReservations(): void {
    this.loading.set(true);
    this.errorMessage.set(null);
    this.reservationService
      .queryAllAdmin({
        status: this.statusFilter(),
        size: 100,
        sort: ['startTime,asc'],
      })
      .subscribe({
        next: res => {
          this.reservations.set(res.body ?? []);
          this.loading.set(false);
        },
        error: err => {
          this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudieron cargar las reservas.'));
          this.loading.set(false);
        },
      });
  }

  onStatusFilterChange(status: ReservationStatus | ''): void {
    this.statusFilter.set(status);
    this.closeReasonAction();
    this.loadReservations();
  }

  approve(res: IReservation): void {
    if (this.isOffline()) {
      this.errorMessage.set('Sin conexión: no es posible aprobar reservas hasta recuperar la conectividad.');
      return;
    }
    this.processingId.set(res.id);
    this.successMessage.set(null);
    this.errorMessage.set(null);
    this.closeReasonAction();

    this.reservationService.approve(res.id).subscribe({
      next: updated => {
        this.processingId.set(null);
        this.successMessage.set(`Reserva #${updated.id} aprobada (Confirmada) para ${updated.spaceCode}.`);
        this.loadReservations();
      },
      error: err => {
        this.processingId.set(null);
        this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudo aprobar la reserva.'));
      },
    });
  }

  openReasonAction(id: number, type: 'REJECT' | 'CANCEL'): void {
    this.activeReasonAction.set({ id, type });
    this.reasonForm.reset({ reason: '' });
    this.errorMessage.set(null);
    this.successMessage.set(null);
  }

  closeReasonAction(): void {
    this.activeReasonAction.set(null);
    this.reasonForm.reset({ reason: '' });
  }

  submitReasonAction(): void {
    if (this.isOffline()) {
      this.errorMessage.set('Sin conexión: no es posible rechazar ni cancelar reservas hasta recuperar la conectividad.');
      return;
    }
    const action = this.activeReasonAction();
    if (!action || this.reasonForm.invalid) {
      this.reasonForm.markAllAsTouched();
      return;
    }

    const reason = (this.reasonForm.get('reason')?.value ?? '').trim();
    this.processingId.set(action.id);
    this.errorMessage.set(null);
    this.successMessage.set(null);

    const obs$ =
      action.type === 'REJECT' ? this.reservationService.reject(action.id, reason) : this.reservationService.cancel(action.id, reason);

    obs$.subscribe({
      next: updated => {
        this.processingId.set(null);
        this.closeReasonAction();
        this.successMessage.set(
          action.type === 'REJECT'
            ? `Reserva #${updated.id} rechazada correctamente.`
            : `Reserva #${updated.id} cancelada administrativamente.`,
        );
        this.loadReservations();
      },
      error: err => {
        this.processingId.set(null);
        this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudo completar la operación.'));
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
}
