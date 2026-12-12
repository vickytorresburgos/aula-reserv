import { TestBed } from '@angular/core/testing';

import { NetworkStatusService } from './network-status.service';

describe('NetworkStatusService', () => {
  let service: NetworkStatusService;

  beforeEach(() => {
    Object.defineProperty(window.navigator, 'onLine', { configurable: true, value: true });
    TestBed.configureTestingModule({});
    service = TestBed.inject(NetworkStatusService);
  });

  afterEach(() => {
    service.ngOnDestroy();
  });

  it('should react to browser offline and online events', () => {
    // Arrange
    expect(service.isOnline()).toBe(true);
    expect(service.isOffline()).toBe(false);

    // Act: transition offline
    window.dispatchEvent(new Event('offline'));

    // Assert
    expect(service.isOnline()).toBe(false);
    expect(service.isOffline()).toBe(true);

    // Act: transition back online
    window.dispatchEvent(new Event('online'));

    // Assert
    expect(service.isOnline()).toBe(true);
    expect(service.isOffline()).toBe(false);
  });
});
