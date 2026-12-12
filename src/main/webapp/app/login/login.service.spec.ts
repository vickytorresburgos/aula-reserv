import { TestBed } from '@angular/core/testing';
import { EMPTY } from 'rxjs';

import { AccountService } from 'app/core/auth/account.service';
import { AuthServerProvider } from 'app/core/auth/auth-jwt.service';
import { SpaceOfflineCatalogService } from 'app/core/pwa/space-offline-catalog.service';
import { LoginService } from './login.service';

describe('LoginService', () => {
  let loginService: LoginService;
  let accountService: jest.Mocked<Pick<AccountService, 'authenticate' | 'identity'>>;
  let authServerProvider: jest.Mocked<Pick<AuthServerProvider, 'login' | 'logout'>>;
  let offlineCatalogService: jest.Mocked<Pick<SpaceOfflineCatalogService, 'clear'>>;

  beforeEach(() => {
    accountService = {
      authenticate: jest.fn(),
      identity: jest.fn(),
    };
    authServerProvider = {
      login: jest.fn(),
      logout: jest.fn(() => EMPTY),
    };
    offlineCatalogService = {
      clear: jest.fn(),
    };

    TestBed.configureTestingModule({
      providers: [
        LoginService,
        { provide: AccountService, useValue: accountService },
        { provide: AuthServerProvider, useValue: authServerProvider },
        { provide: SpaceOfflineCatalogService, useValue: offlineCatalogService },
      ],
    });
    loginService = TestBed.inject(LoginService);
  });

  it('should clear offline spaces catalog and authentication state on logout', () => {
    // Act
    loginService.logout();

    // Assert
    expect(offlineCatalogService.clear).toHaveBeenCalledTimes(1);
    expect(authServerProvider.logout).toHaveBeenCalledTimes(1);
    expect(accountService.authenticate).toHaveBeenCalledWith(null);
  });
});
