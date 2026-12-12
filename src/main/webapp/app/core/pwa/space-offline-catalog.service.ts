import { Injectable, Signal, computed, signal } from '@angular/core';

import { ISpace, SpaceType } from 'app/features/spaces/space.model';

export interface OfflineSpaceFilter {
  search?: string | null;
  type?: SpaceType | '' | null;
  minCapacity?: number | null;
  location?: string | null;
}

export interface OfflineSpaceCatalogSnapshot {
  spaces: ISpace[];
  updatedAt: string;
}

const STORAGE_KEY = 'aulareserv.offline.spaces.catalog.v1';

/**
 * Explicit local storage manager for the non-PII university spaces catalog (ADR-06).
 *
 * Security boundaries:
 * - Stores ONLY public catalog fields of `ISpace` plus an ISO-8601 `updatedAt` timestamp.
 * - Never stores JWT tokens, passwords, reservations, or user personal data.
 * - Explicitly cleared on user logout to prevent cross-user leakage on shared devices.
 */
@Injectable({ providedIn: 'root' })
export class SpaceOfflineCatalogService {
  readonly snapshot: Signal<OfflineSpaceCatalogSnapshot | null>;
  readonly lastUpdatedAt: Signal<string | null>;
  readonly hasCatalog: Signal<boolean>;

  private readonly snapshotState = signal<OfflineSpaceCatalogSnapshot | null>(this.readFromStorage());

  constructor() {
    this.snapshot = this.snapshotState.asReadonly();
    this.lastUpdatedAt = computed(() => this.snapshotState()?.updatedAt ?? null);
    this.hasCatalog = computed(() => {
      const snap = this.snapshotState();
      return Boolean(snap && snap.spaces.length > 0);
    });
  }

  saveCatalog(spaces: ISpace[], now: Date = new Date()): OfflineSpaceCatalogSnapshot {
    const sanitized: ISpace[] = spaces.map(space => ({
      id: space.id,
      code: space.code,
      name: space.name,
      type: space.type,
      location: space.location,
      capacity: space.capacity,
      status: space.status,
      description: space.description ?? null,
      professorOnly: Boolean(space.professorOnly),
      requiresApproval: Boolean(space.requiresApproval),
    }));

    const snapshot: OfflineSpaceCatalogSnapshot = {
      spaces: sanitized,
      updatedAt: now.toISOString(),
    };

    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(snapshot));
    } catch {
      // Ignore storage quota/privacy-mode errors while still keeping in-memory snapshot
    }
    this.snapshotState.set(snapshot);
    return snapshot;
  }

  getSnapshot(): OfflineSpaceCatalogSnapshot | null {
    return this.snapshotState();
  }

  filterLocally(filter: OfflineSpaceFilter): ISpace[] {
    const spaces = this.snapshotState()?.spaces ?? [];
    const search = filter.search?.trim().toLowerCase() ?? '';
    const location = filter.location?.trim().toLowerCase() ?? '';
    const minCapacity = filter.minCapacity ?? null;
    const type = filter.type ?? '';

    return spaces.filter(space => {
      if (type && space.type !== type) {
        return false;
      }
      if (minCapacity != null && space.capacity < minCapacity) {
        return false;
      }
      if (location && !space.location.toLowerCase().includes(location)) {
        return false;
      }
      if (search && !space.code.toLowerCase().includes(search) && !space.name.toLowerCase().includes(search)) {
        return false;
      }
      return true;
    });
  }

  clear(): void {
    try {
      window.localStorage.removeItem(STORAGE_KEY);
    } catch {
      // Ignore storage access errors
    }
    this.snapshotState.set(null);
  }

  private readFromStorage(): OfflineSpaceCatalogSnapshot | null {
    try {
      const raw = window.localStorage.getItem(STORAGE_KEY);
      if (!raw) {
        return null;
      }
      const parsed = JSON.parse(raw) as Partial<OfflineSpaceCatalogSnapshot>;
      if (!Array.isArray(parsed.spaces) || typeof parsed.updatedAt !== 'string') {
        return null;
      }
      return { spaces: parsed.spaces, updatedAt: parsed.updatedAt };
    } catch {
      return null;
    }
  }
}
