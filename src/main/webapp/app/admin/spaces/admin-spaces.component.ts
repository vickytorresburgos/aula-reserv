import { Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import SharedModule from 'app/shared/shared.module';
import { NetworkStatusService } from 'app/core/pwa/network-status.service';
import { resolveDomainErrorMessage } from 'app/shared/error/domain-error.util';
import {
  ISpace,
  SPACE_STATUS_OPTIONS,
  SPACE_TYPE_OPTIONS,
  SpaceStatus,
  SpaceType,
  getSpaceStatusMeta,
  getSpaceTypeLabel,
} from 'app/features/spaces/space.model';
import { SpaceService } from 'app/features/spaces/space.service';

@Component({
  selector: 'jhi-admin-spaces',
  templateUrl: './admin-spaces.component.html',
  imports: [SharedModule, ReactiveFormsModule],
})
export default class AdminSpacesComponent implements OnInit {
  readonly spaceTypes = SPACE_TYPE_OPTIONS;
  readonly spaceStatuses = SPACE_STATUS_OPTIONS;

  spaces = signal<ISpace[]>([]);
  loading = signal(false);
  saving = signal(false);
  editingId = signal<number | null>(null);
  confirmDeleteId = signal<number | null>(null);
  successMessage = signal<string | null>(null);
  errorMessage = signal<string | null>(null);
  isOffline = inject(NetworkStatusService).isOffline;

  spaceForm = inject(FormBuilder).group({
    code: ['', [Validators.required, Validators.maxLength(50)]],
    name: ['', [Validators.required, Validators.maxLength(120)]],
    type: ['CLASSROOM' as SpaceType, [Validators.required]],
    location: ['', [Validators.required, Validators.maxLength(150)]],
    capacity: [30, [Validators.required, Validators.min(1)]],
    status: ['AVAILABLE' as SpaceStatus, [Validators.required]],
    description: ['', [Validators.maxLength(500)]],
    professorOnly: [false],
    requiresApproval: [true],
  });

  private readonly spaceService = inject(SpaceService);

  ngOnInit(): void {
    this.loadSpaces();
  }

  loadSpaces(): void {
    this.loading.set(true);
    this.errorMessage.set(null);
    this.spaceService.query({ size: 100, sort: ['code,asc'] }).subscribe({
      next: res => {
        this.spaces.set(res.body ?? []);
        this.loading.set(false);
      },
      error: err => {
        this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudieron cargar los espacios.'));
        this.loading.set(false);
      },
    });
  }

  startEdit(space: ISpace): void {
    this.editingId.set(space.id ?? null);
    this.successMessage.set(null);
    this.errorMessage.set(null);
    this.spaceForm.reset({
      code: space.code,
      name: space.name,
      type: space.type,
      location: space.location,
      capacity: space.capacity,
      status: space.status ?? 'AVAILABLE',
      description: space.description ?? '',
      professorOnly: Boolean(space.professorOnly),
      requiresApproval: Boolean(space.requiresApproval),
    });
  }

  resetForm(): void {
    this.editingId.set(null);
    this.spaceForm.reset({
      code: '',
      name: '',
      type: 'CLASSROOM',
      location: '',
      capacity: 30,
      status: 'AVAILABLE',
      description: '',
      professorOnly: false,
      requiresApproval: true,
    });
  }

  saveSpace(): void {
    if (this.isOffline()) {
      this.errorMessage.set('Sin conexión: no es posible crear ni modificar espacios sin conectividad.');
      return;
    }
    if (this.spaceForm.invalid) {
      this.spaceForm.markAllAsTouched();
      return;
    }

    const raw = this.spaceForm.getRawValue();
    const payload: ISpace = {
      code: (raw.code ?? '').trim().toUpperCase(),
      name: (raw.name ?? '').trim(),
      type: raw.type ?? 'CLASSROOM',
      location: (raw.location ?? '').trim(),
      capacity: Number(raw.capacity),
      status: raw.status ?? 'AVAILABLE',
      description: raw.description?.trim() ? raw.description.trim() : null,
      professorOnly: Boolean(raw.professorOnly),
      requiresApproval: Boolean(raw.requiresApproval),
    };

    this.saving.set(true);
    this.successMessage.set(null);
    this.errorMessage.set(null);

    const currentEditId = this.editingId();
    const req$ = currentEditId ? this.spaceService.update(currentEditId, payload) : this.spaceService.create(payload);

    req$.subscribe({
      next: saved => {
        this.saving.set(false);
        this.successMessage.set(
          currentEditId ? `Espacio ${saved.code} actualizado correctamente.` : `Espacio ${saved.code} creado correctamente.`,
        );
        this.resetForm();
        this.loadSpaces();
      },
      error: err => {
        this.saving.set(false);
        this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudo guardar el espacio.'));
      },
    });
  }

  changeStatus(space: ISpace, newStatus: SpaceStatus): void {
    if (this.isOffline()) {
      this.errorMessage.set('Sin conexión: no es posible cambiar el estado de un espacio.');
      return;
    }
    if (!space.id || space.status === newStatus) {
      return;
    }
    this.successMessage.set(null);
    this.errorMessage.set(null);
    this.spaceService.updateStatus(space.id, newStatus).subscribe({
      next: updated => {
        this.successMessage.set(`Estado del espacio ${updated.code} actualizado a ${getSpaceStatusMeta(updated.status).label}.`);
        this.loadSpaces();
      },
      error: err => {
        this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudo actualizar el estado del espacio.'));
      },
    });
  }

  requestDelete(id: number): void {
    this.confirmDeleteId.set(id);
    this.errorMessage.set(null);
    this.successMessage.set(null);
  }

  dismissDelete(): void {
    this.confirmDeleteId.set(null);
  }

  confirmDelete(space: ISpace): void {
    if (this.isOffline()) {
      this.errorMessage.set('Sin conexión: no es posible eliminar espacios.');
      return;
    }
    if (!space.id) {
      return;
    }
    this.spaceService.delete(space.id).subscribe({
      next: () => {
        this.confirmDeleteId.set(null);
        this.successMessage.set(`Espacio ${space.code} eliminado correctamente.`);
        if (this.editingId() === space.id) {
          this.resetForm();
        }
        this.loadSpaces();
      },
      error: err => {
        this.confirmDeleteId.set(null);
        this.errorMessage.set(resolveDomainErrorMessage(err, 'No se pudo eliminar el espacio.'));
      },
    });
  }

  typeLabel(type: SpaceType): string {
    return getSpaceTypeLabel(type);
  }

  statusMeta(status?: SpaceStatus): { label: string; badgeClass: string } {
    return getSpaceStatusMeta(status);
  }
}
