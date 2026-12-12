export type SpaceType = 'CLASSROOM' | 'LABORATORY' | 'STUDY_ROOM' | 'AUDITORIUM';

export type SpaceStatus = 'AVAILABLE' | 'MAINTENANCE' | 'INACTIVE';

export interface ISpace {
  id?: number;
  code: string;
  name: string;
  type: SpaceType;
  location: string;
  capacity: number;
  status?: SpaceStatus;
  description?: string | null;
  professorOnly?: boolean;
  requiresApproval?: boolean;
  createdDate?: string | null;
  lastModifiedDate?: string | null;
}

export interface ISpaceAvailabilitySlot {
  startTime: string;
  endTime: string;
  status: string;
}

export interface ISpaceAvailability {
  spaceId: number;
  spaceCode: string;
  spaceName: string;
  from: string;
  to: string;
  occupiedSlots: ISpaceAvailabilitySlot[];
}

export interface ISpaceFilterParams {
  type?: SpaceType | '';
  minCapacity?: number | null;
  location?: string;
  search?: string;
  status?: SpaceStatus | '';
  availableFrom?: string;
  availableTo?: string;
  page?: number;
  size?: number;
  sort?: string[];
}

export const SPACE_TYPE_OPTIONS: { value: SpaceType; label: string }[] = [
  { value: 'CLASSROOM', label: 'Aula' },
  { value: 'LABORATORY', label: 'Laboratorio' },
  { value: 'STUDY_ROOM', label: 'Sala de estudio' },
  { value: 'AUDITORIUM', label: 'Auditorio' },
];

export const SPACE_STATUS_OPTIONS: { value: SpaceStatus; label: string; badgeClass: string }[] = [
  { value: 'AVAILABLE', label: 'Disponible', badgeClass: 'bg-success' },
  { value: 'MAINTENANCE', label: 'Mantenimiento', badgeClass: 'bg-warning text-dark' },
  { value: 'INACTIVE', label: 'Inactivo', badgeClass: 'bg-secondary' },
];

export function getSpaceTypeLabel(type?: SpaceType): string {
  return SPACE_TYPE_OPTIONS.find(o => o.value === type)?.label ?? type ?? '';
}

export function getSpaceStatusMeta(status?: SpaceStatus): { label: string; badgeClass: string } {
  const found = SPACE_STATUS_OPTIONS.find(o => o.value === status);
  return found ? { label: found.label, badgeClass: found.badgeClass } : { label: status ?? '', badgeClass: 'bg-secondary' };
}
