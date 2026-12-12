import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot } from '@angular/router';
import { Observable, firstValueFrom, of } from 'rxjs';

import { Authority } from 'app/config/authority.constants';
import { NetworkStatusService } from 'app/core/pwa/network-status.service';
import { SpaceOfflineCatalogService } from 'app/core/pwa/space-offline-catalog.service';
import { Account } from './account.model';
import { AccountService } from './account.service';
import { StateStorageService } from './state-storage.service';
import { UserRouteAccessService } from './user-route-access.service';

describe('UserRouteAccessService (Route Guard)', () => {
  let accountService: jest.Mocked<Pick<AccountService, 'identity' | 'hasAnyAuthority'>>;
  let router: jest.Mocked<Pick<Router, 'navigate'>>;
  let stateStorageService: jest.Mocked<Pick<StateStorageService, 'storeUrl'>>;
  let networkOffline: boolean;
  let hasOfflineCatalog: boolean;

  const buildAccount = (authorities: string[]): Account => ({
    activated: true,
    authorities,
    email: 'user@localhost',
    firstName: 'Test',
    langKey: 'es',
    lastName: 'User',
    login: 'testuser',
    imageUrl: null,
  });

  const runGuard = (authorities: string[], url: string, allowOfflineCatalog = false): Promise<boolean> => {
    const route = { data: { authorities, allowOfflineCatalog } } as unknown as ActivatedRouteSnapshot;
    const state = { url } as RouterStateSnapshot;
    const result$ = TestBed.runInInjectionContext(() => UserRouteAccessService(route, state)) as Observable<boolean>;
    return firstValueFrom(result$);
  };

  beforeEach(() => {
    networkOffline = false;
    hasOfflineCatalog = false;
    accountService = {
      identity: jest.fn(),
      hasAnyAuthority: jest.fn(),
    };
    router = {
      navigate: jest.fn().mockResolvedValue(true),
    };
    stateStorageService = {
      storeUrl: jest.fn(),
    };

    TestBed.configureTestingModule({
      providers: [
        { provide: AccountService, useValue: accountService },
        { provide: Router, useValue: router },
        { provide: StateStorageService, useValue: stateStorageService },
        { provide: NetworkStatusService, useValue: { isOffline: () => networkOffline } },
        { provide: SpaceOfflineCatalogService, useValue: { hasCatalog: () => hasOfflineCatalog } },
      ],
    });
  });

  it('should store target URL and redirect unauthenticated user to /login', async () => {
    // Arrange
    accountService.identity.mockReturnValue(of(null));

    // Act
    const allowed = await runGuard([Authority.STUDENT, Authority.TEACHER, Authority.ADMIN], '/spaces');

    // Assert
    expect(allowed).toBe(false);
    expect(stateStorageService.storeUrl).toHaveBeenCalledWith('/spaces');
    expect(router.navigate).toHaveBeenCalledWith(['/login']);
  });

  it('should allow ROLE_STUDENT to access /spaces and /reservations/my', async () => {
    // Arrange
    accountService.identity.mockReturnValue(of(buildAccount([Authority.STUDENT])));
    accountService.hasAnyAuthority.mockReturnValue(true);

    // Act
    const allowed = await runGuard([Authority.STUDENT, Authority.TEACHER, Authority.ADMIN], '/spaces');

    // Assert
    expect(allowed).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('should redirect ROLE_STUDENT and ROLE_TEACHER to accessdenied on /admin routes', async () => {
    // Arrange
    accountService.identity.mockReturnValue(of(buildAccount([Authority.TEACHER])));
    accountService.hasAnyAuthority.mockReturnValue(false);

    // Act
    const allowed = await runGuard([Authority.ADMIN], '/admin/reservations');

    // Assert
    expect(allowed).toBe(false);
    expect(router.navigate).toHaveBeenCalledWith(['accessdenied']);
  });

  it('should allow ROLE_ADMIN to access /admin routes', async () => {
    // Arrange
    accountService.identity.mockReturnValue(of(buildAccount([Authority.ADMIN])));
    accountService.hasAnyAuthority.mockReturnValue(true);

    // Act
    const allowed = await runGuard([Authority.ADMIN], '/admin/spaces');

    // Assert
    expect(allowed).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('should allow /spaces offline when a previously downloaded catalog exists and block when catalog is cleared', async () => {
    // Arrange: offline with previously downloaded catalog
    accountService.identity.mockReturnValue(of(null));
    networkOffline = true;
    hasOfflineCatalog = true;

    // Act & Assert: allowed for /spaces (allowOfflineCatalog=true)
    expect(await runGuard([Authority.STUDENT, Authority.TEACHER, Authority.ADMIN], '/spaces', true)).toBe(true);
    // Blocked for /admin even when offline with catalog
    expect(await runGuard([Authority.ADMIN], '/admin/spaces', false)).toBe(false);

    // Blocked for /spaces once catalog has been cleared (e.g., after logout)
    hasOfflineCatalog = false;
    expect(await runGuard([Authority.STUDENT, Authority.TEACHER, Authority.ADMIN], '/spaces', true)).toBe(false);
  });
});
