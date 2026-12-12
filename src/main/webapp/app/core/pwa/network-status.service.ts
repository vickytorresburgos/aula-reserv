import { Injectable, OnDestroy, Signal, computed, signal } from '@angular/core';

/**
 * Tracks browser connectivity state reactively using `navigator.onLine`
 * and window `online`/`offline` events so the UI can show clear status
 * banners and disable mutating operations when offline (ADR-06).
 */
@Injectable({ providedIn: 'root' })
export class NetworkStatusService implements OnDestroy {
  readonly isOnline: Signal<boolean>;
  readonly isOffline: Signal<boolean>;

  private readonly onlineState = signal<boolean>(typeof navigator !== 'undefined' ? navigator.onLine : true);

  constructor() {
    this.isOnline = this.onlineState.asReadonly();
    this.isOffline = computed(() => !this.onlineState());
    if (typeof window !== 'undefined') {
      window.addEventListener('online', this.handleOnline);
      window.addEventListener('offline', this.handleOffline);
    }
  }

  ngOnDestroy(): void {
    if (typeof window !== 'undefined') {
      window.removeEventListener('online', this.handleOnline);
      window.removeEventListener('offline', this.handleOffline);
    }
  }

  private readonly handleOnline = (): void => {
    this.onlineState.set(true);
  };

  private readonly handleOffline = (): void => {
    this.onlineState.set(false);
  };
}
