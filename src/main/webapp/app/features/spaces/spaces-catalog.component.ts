import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { RouterModule } from '@angular/router';
import dayjs from 'dayjs/esm';

import SharedModule from 'app/shared/shared.module';
import { AccountService } from 'app/core/auth/account.service';
import { Authority } from 'app/config/authority.constants';
import { NetworkStatusService } from 'app/core/pwa/network-status.service';
import { SpaceOfflineCatalogService } from 'app/core/pwa/space-offline-catalog.service';
import { INSTITUTIONAL_TIMEZONE, formatUtcInstantToZone, toUtcInstantIso } from 'app/shared/date/utc-datetime.util';
import { resolveDomainErrorMessage } from 'app/shared/error/domain-error.util';
import { ReservationService } from 'app/features/reservations/reservation.service';
import { ISpace, ISpaceAvailability, SPACE_TYPE_OPTIONS, SpaceType, getSpaceTypeLabel } from './space.model';
import { SpaceService } from './space.service';

export interface HourlySlotView {
  hour: number;
  label: string;
  occupied: boolean;
}

function startBeforeEndValidator(group: AbstractControl): ValidationErrors | null {
  const start = Number(group.get('startHour')?.value);
  const end = Number(group.get('endHour')?.value);
  if (!Number.isNaN(start) && !Number.isNaN(end) && start >= end) {
    return { invalidTimeOrder: true };
  }
  return null;
}

@Component({
  selector: 'jhi-spaces-catalog',
  templateUrl: './spaces-catalog.component.html',
  imports: [SharedModule, ReactiveFormsModule, RouterModule],
})
export default class SpacesCatalogComponent implements OnInit {
  readonly spaceTypes = SPACE_TYPE_OPTIONS;
  readonly startHours = Array.from({ length: 13 }, (_, i) => i + 8); // 08..20
  readonly endHours = Array.from({ length: 13 }, (_, i) => i + 9); // 09..21

  spaces = signal<ISpace[]>([]);
  loadingSpaces = signal(false);
  spacesError = signal<string | null>(null);

  selectedSpace = signal<ISpace | null>(null);
  availability = signal<ISpaceAvailability | null>(null);
  loadingAvailability = signal(false);

  submittingReservation = signal(false);
  reservationSuccess = signal<string | null>(null);
  reservationError = signal<string | null>(null);
  usingOfflineCatalog = signal(false);

  account = inject(AccountService).trackCurrentAccount();
  isOffline = inject(NetworkStatusService).isOffline;
  catalogLastUpdatedLabel = computed(() => {
    const updatedAt = this.spaceOfflineCatalogService.lastUpdatedAt();
    return updatedAt ? formatUtcInstantToZone(updatedAt, INSTITUTIONAL_TIMEZONE, 'DD/MM/YYYY HH:mm') : null;
  });

  filterForm = inject(FormBuilder).group({
    search: [''],
    type: ['' as SpaceType | ''],
    minCapacity: [null as number | null, [Validators.min(1)]],
    location: [''],
  });

  reservationForm = inject(FormBuilder).group(
    {
      date: [this.defaultTomorrowDate(), [Validators.required]],
      startHour: [10, [Validators.required, Validators.min(8), Validators.max(20)]],
      endHour: [11, [Validators.required, Validators.min(9), Validators.max(21)]],
      purpose: ['', [Validators.required, Validators.minLength(5), Validators.maxLength(250)]],
    },
    { validators: startBeforeEndValidator },
  );

  hourlySlots = computed<HourlySlotView[]>(() => {
    const avail = this.availability();
    const dateStr = this.reservationForm.get('date')?.value ?? this.defaultTomorrowDate();
    return this.startHours.map(hour => {
      const slotStart = new Date(toUtcInstantIso(dateStr, hour, INSTITUTIONAL_TIMEZONE)).getTime();
      const slotEnd = new Date(toUtcInstantIso(dateStr, hour + 1, INSTITUTIONAL_TIMEZONE)).getTime();
      const occupied =
        avail?.occupiedSlots.some(occ => {
          const occStart = new Date(occ.startTime).getTime();
          const occEnd = new Date(occ.endTime).getTime();
          return occStart < slotEnd && occEnd > slotStart;
        }) ?? false;
      const paddedStart = String(hour).padStart(2, '0');
      const paddedEnd = String(hour + 1).padStart(2, '0');
      return { hour, label: `${paddedStart}:00 - ${paddedEnd}:00`, occupied };
    });
  });

  isStudentOnly = computed(() => {
    const roles = this.account()?.authorities ?? [];
    return roles.includes(Authority.STUDENT) && !roles.includes(Authority.TEACHER) && !roles.includes(Authority.ADMIN);
  });

  private readonly spaceService = inject(SpaceService);
  private readonly reservationService = inject(ReservationService);
  private readonly spaceOfflineCatalogService = inject(SpaceOfflineCatalogService);

  ngOnInit(): void {
    this.loadSpaces();
  }

  loadSpaces(): void {
    if (this.filterForm.invalid) {
      this.filterForm.markAllAsTouched();
      return;
    }
    const { search, type, minCapacity, location } = this.filterForm.getRawValue();
    const filter = {
      search: search ?? '',
      type: type ?? '',
      minCapacity,
      location: location ?? '',
    };

    if (this.isOffline()) {
      this.loadSpacesFromOfflineCatalog(filter);
      return;
    }

    this.loadingSpaces.set(true);
    this.spacesError.set(null);
    const isUnfiltered = !filter.search.trim() && !filter.type && filter.minCapacity == null && !filter.location.trim();

    this.spaceService
      .query({
        ...filter,
        size: 50,
        sort: ['code,asc'],
      })
      .subscribe({
        next: res => {
          const items = res.body ?? [];
          this.spaces.set(items);
          this.usingOfflineCatalog.set(false);
          if (isUnfiltered) {
            this.spaceOfflineCatalogService.saveCatalog(items);
          }
          this.loadingSpaces.set(false);
        },
        error: err => {
          if (err?.status === 0 && this.spaceOfflineCatalogService.hasCatalog()) {
            this.loadSpacesFromOfflineCatalog(filter);
          } else {
            this.spacesError.set(resolveDomainErrorMessage(err, 'No se pudieron cargar los espacios disponibles.'));
            this.loadingSpaces.set(false);
          }
        },
      });
  }

  clearFilters(): void {
    this.filterForm.reset({ search: '', type: '', minCapacity: null, location: '' });
    this.loadSpaces();
  }

  selectSpace(space: ISpace): void {
    this.selectedSpace.set(space);
    this.reservationSuccess.set(null);
    this.reservationError.set(null);
    if (this.isOffline()) {
      this.availability.set(null);
      return;
    }
    this.loadAvailability();
  }

  closeSelection(): void {
    this.selectedSpace.set(null);
    this.availability.set(null);
    this.reservationSuccess.set(null);
    this.reservationError.set(null);
  }

  loadAvailability(): void {
    const space = this.selectedSpace();
    const dateStr = this.reservationForm.get('date')?.value;
    if (!space?.id || !dateStr) {
      return;
    }
    if (this.isOffline()) {
      this.availability.set(null);
      this.loadingAvailability.set(false);
      return;
    }
    this.loadingAvailability.set(true);
    const fromUtc = toUtcInstantIso(dateStr, 8, INSTITUTIONAL_TIMEZONE);
    const toUtc = toUtcInstantIso(dateStr, 21, INSTITUTIONAL_TIMEZONE);
    this.reservationService.getAvailability(space.id, fromUtc, toUtc).subscribe({
      next: avail => {
        this.availability.set(avail);
        this.loadingAvailability.set(false);
      },
      error: err => {
        this.availability.set(null);
        this.reservationError.set(resolveDomainErrorMessage(err, 'No se pudo consultar la disponibilidad del espacio.'));
        this.loadingAvailability.set(false);
      },
    });
  }

  submitReservation(): void {
    if (this.isOffline()) {
      this.reservationError.set('Sin conexión: no es posible crear solicitudes de reserva hasta recuperar la conectividad.');
      return;
    }
    const space = this.selectedSpace();
    if (!space?.id || this.reservationForm.invalid) {
      this.reservationForm.markAllAsTouched();
      return;
    }

    const { date, startHour, endHour, purpose } = this.reservationForm.getRawValue();
    if (!date || startHour == null || endHour == null || !purpose) {
      return;
    }

    this.submittingReservation.set(true);
    this.reservationSuccess.set(null);
    this.reservationError.set(null);

    const startTime = toUtcInstantIso(date, Number(startHour), INSTITUTIONAL_TIMEZONE);
    const endTime = toUtcInstantIso(date, Number(endHour), INSTITUTIONAL_TIMEZONE);

    this.reservationService
      .create({
        spaceId: space.id,
        startTime,
        endTime,
        purpose: purpose.trim(),
      })
      .subscribe({
        next: created => {
          this.submittingReservation.set(false);
          const localStart = formatUtcInstantToZone(created.startTime, INSTITUTIONAL_TIMEZONE, 'DD/MM/YYYY HH:mm');
          const localEnd = formatUtcInstantToZone(created.endTime, INSTITUTIONAL_TIMEZONE, 'HH:mm');
          this.reservationSuccess.set(
            `Solicitud #${created.id} registrada en estado Pendiente para ${created.spaceCode} (${localStart} - ${localEnd}).`,
          );
          this.reservationForm.patchValue({ purpose: '' });
          this.reservationForm.get('purpose')?.markAsUntouched();
          this.loadAvailability();
        },
        error: err => {
          this.submittingReservation.set(false);
          this.reservationError.set(resolveDomainErrorMessage(err, 'No se pudo registrar la solicitud de reserva.'));
        },
      });
  }

  typeLabel(type?: SpaceType): string {
    return getSpaceTypeLabel(type);
  }

  private loadSpacesFromOfflineCatalog(filter: {
    search: string;
    type: SpaceType | '';
    minCapacity: number | null;
    location: string;
  }): void {
    this.loadingSpaces.set(false);
    this.availability.set(null);
    if (!this.spaceOfflineCatalogService.hasCatalog()) {
      this.usingOfflineCatalog.set(false);
      this.spaces.set([]);
      this.spacesError.set('Sin conexión y sin catálogo descargado previamente. Conectate a internet para sincronizar los espacios.');
      return;
    }
    this.spacesError.set(null);
    this.usingOfflineCatalog.set(true);
    this.spaces.set(this.spaceOfflineCatalogService.filterLocally(filter));
  }

  private defaultTomorrowDate(): string {
    return dayjs().add(1, 'day').format('YYYY-MM-DD');
  }
}
