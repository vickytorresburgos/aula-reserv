import { TestBed } from '@angular/core/testing';

import { ISpace } from 'app/features/spaces/space.model';
import { SpaceOfflineCatalogService } from './space-offline-catalog.service';

describe('SpaceOfflineCatalogService', () => {
  let service: SpaceOfflineCatalogService;

  const sampleSpaces: ISpace[] = [
    {
      id: 1,
      code: 'AULA-101',
      name: 'Aula Magna',
      type: 'CLASSROOM',
      location: 'Edificio Central',
      capacity: 60,
      status: 'AVAILABLE',
      description: 'Con proyector',
      professorOnly: false,
      requiresApproval: true,
    },
    {
      id: 2,
      code: 'LAB-01',
      name: 'Laboratorio Redes',
      type: 'LABORATORY',
      location: 'Pabellon Sur',
      capacity: 25,
      status: 'AVAILABLE',
      professorOnly: true,
      requiresApproval: true,
    },
  ];

  beforeEach(() => {
    window.localStorage.clear();
    TestBed.configureTestingModule({});
    service = TestBed.inject(SpaceOfflineCatalogService);
  });

  afterEach(() => {
    window.localStorage.clear();
  });

  it('should persist only non-PII space catalog fields with updatedAt timestamp and filter locally', () => {
    // Arrange
    const fixedDate = new Date('2026-12-10T15:30:00.000Z');
    const pollutedSpace = { ...sampleSpaces[0], secretToken: 'SHOULD_NOT_BE_STORED', userEmail: 'private@localhost' } as unknown as ISpace;

    // Act
    const saved = service.saveCatalog([pollutedSpace, sampleSpaces[1]], fixedDate);

    // Assert
    expect(saved.updatedAt).toBe('2026-12-10T15:30:00.000Z');
    expect(service.hasCatalog()).toBe(true);
    expect(service.lastUpdatedAt()).toBe('2026-12-10T15:30:00.000Z');

    const rawStored = window.localStorage.getItem('aulareserv.offline.spaces.catalog.v1') ?? '';
    expect(rawStored).not.toContain('SHOULD_NOT_BE_STORED');
    expect(rawStored).not.toContain('private@localhost');

    // Local filtering offline
    expect(service.filterLocally({ type: 'LABORATORY' })).toHaveLength(1);
    expect(service.filterLocally({ minCapacity: 50 })).toHaveLength(1);
    expect(service.filterLocally({ location: 'sur' })).toHaveLength(1);
    expect(service.filterLocally({ search: 'magna' })).toHaveLength(1);
  });

  it('should clear persisted catalog completely on clear()', () => {
    // Arrange
    service.saveCatalog(sampleSpaces, new Date('2026-12-10T15:30:00.000Z'));
    expect(service.hasCatalog()).toBe(true);

    // Act
    service.clear();

    // Assert
    expect(service.hasCatalog()).toBe(false);
    expect(service.getSnapshot()).toBeNull();
    expect(window.localStorage.getItem('aulareserv.offline.spaces.catalog.v1')).toBeNull();
  });
});
