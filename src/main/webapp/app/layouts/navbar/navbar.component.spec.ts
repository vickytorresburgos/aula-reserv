jest.mock('app/login/login.service');

import { ComponentFixture, TestBed, waitForAsync } from '@angular/core/testing';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { TranslateModule } from '@ngx-translate/core';
import { FaIconLibrary } from '@fortawesome/angular-fontawesome';

import { fontAwesomeIcons } from 'app/config/font-awesome-icons';
import { Authority } from 'app/config/authority.constants';
import { ProfileInfo } from 'app/layouts/profiles/profile-info.model';
import { Account } from 'app/core/auth/account.model';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/layouts/profiles/profile.service';
import { LoginService } from 'app/login/login.service';

import NavbarComponent from './navbar.component';

describe('Navbar Component', () => {
  let comp: NavbarComponent;
  let fixture: ComponentFixture<NavbarComponent>;
  let accountService: AccountService;
  let profileService: ProfileService;

  const accountWithRoles = (authorities: string[]): Account => ({
    activated: true,
    authorities,
    email: 'user@localhost',
    firstName: 'John',
    langKey: 'es',
    lastName: 'Doe',
    login: 'john.doe',
    imageUrl: '',
  });

  beforeEach(waitForAsync(() => {
    TestBed.configureTestingModule({
      imports: [NavbarComponent, TranslateModule.forRoot()],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), LoginService],
    }).compileComponents();
  }));

  beforeEach(() => {
    TestBed.inject(FaIconLibrary).addIcons(...fontAwesomeIcons);
    fixture = TestBed.createComponent(NavbarComponent);
    comp = fixture.componentInstance;
    accountService = TestBed.inject(AccountService);
    profileService = TestBed.inject(ProfileService);
    jest.spyOn(profileService, 'getProfileInfo').mockReturnValue(of(new ProfileInfo()));
  });

  it('should call profileService.getProfileInfo on init', () => {
    comp.ngOnInit();
    expect(profileService.getProfileInfo).toHaveBeenCalled();
  });

  it('should hold current authenticated user in variable account', () => {
    const studentAccount = accountWithRoles([Authority.STUDENT]);
    comp.ngOnInit();
    expect(comp.account()).toBeNull();

    accountService.authenticate(studentAccount);
    expect(comp.account()).toEqual(studentAccount);

    accountService.authenticate(null);
    expect(comp.account()).toBeNull();
  });

  it('should hide protected and admin links for anonymous users', () => {
    accountService.authenticate(null);
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-cy="spacesMenu"]')).toBeNull();
    expect(el.querySelector('[data-cy="myReservationsMenu"]')).toBeNull();
    expect(el.querySelector('[data-cy="adminMenu"]')).toBeNull();
    expect(el.querySelector('[data-cy="login"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="register"]')).not.toBeNull();
  });

  it('should show spaces and my reservations but hide admin menu for ROLE_STUDENT', () => {
    accountService.authenticate(accountWithRoles([Authority.STUDENT]));
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-cy="spacesMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="myReservationsMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="adminMenu"]')).toBeNull();
  });

  it('should show spaces and my reservations but hide admin menu for ROLE_TEACHER', () => {
    accountService.authenticate(accountWithRoles([Authority.TEACHER]));
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-cy="spacesMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="myReservationsMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="adminMenu"]')).toBeNull();
  });

  it('should show admin menu for ROLE_ADMIN', () => {
    accountService.authenticate(accountWithRoles([Authority.ADMIN]));
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-cy="spacesMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="myReservationsMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="adminMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="adminSpacesMenu"]')).not.toBeNull();
    expect(el.querySelector('[data-cy="adminReservationsMenu"]')).not.toBeNull();
  });
});
