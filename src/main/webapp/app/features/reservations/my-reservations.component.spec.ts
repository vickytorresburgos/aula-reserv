import { ComponentFixture, TestBed, waitForAsync } from '@angular/core/testing';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { advanceTo, clear } from 'jest-date-mock';
import { TranslateModule } from '@ngx-translate/core';
import { FaIconLibrary } from '@fortawesome/angular-fontawesome';

import { fontAwesomeIcons } from 'app/config/font-awesome-icons';
import { IReservation } from './reservation.model';
import { ReservationService } from './reservation.service';
import MyReservationsComponent from './my-reservations.component';

describe('MyReservationsComponent', () => {
  const FIXED_NOW = new Date('2026-12-10T13:00:00Z'); // 2026-12-10 10:00 AR

  let comp: MyReservationsComponent;
  let fixture: ComponentFixture<MyReservationsComponent>;
  let reservationService: ReservationService;

  const futurePending: IReservation = {
    id: 42,
    spaceId: 1,
    spaceCode: 'SALA-01',
    spaceName: 'Sala 1',
    spaceType: 'STUDY_ROOM',
    userId: 3,
    userLogin: 'student',
    startTime: '2026-12-11T13:00:00Z',
    endTime: '2026-12-11T15:00:00Z',
    status: 'PENDING',
    purpose: 'Estudio para examen',
  };

  beforeEach(waitForAsync(() => {
    TestBed.configureTestingModule({
      imports: [MyReservationsComponent, TranslateModule.forRoot()],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
  }));

  beforeEach(() => {
    advanceTo(FIXED_NOW);
    TestBed.inject(FaIconLibrary).addIcons(...fontAwesomeIcons);
    fixture = TestBed.createComponent(MyReservationsComponent);
    comp = fixture.componentInstance;
    reservationService = TestBed.inject(ReservationService);
    jest.spyOn(reservationService, 'queryMy').mockReturnValue(of(new HttpResponse({ body: [futurePending] })));
  });

  afterEach(() => {
    clear();
  });

  it('should load own reservations and allow cancelling future PENDING/CONFIRMED reservations', () => {
    // Arrange
    jest.spyOn(reservationService, 'cancel').mockReturnValue(of({ ...futurePending, status: 'CANCELLED' }));

    // Act
    fixture.detectChanges();
    const cancellable = comp.canCancel(futurePending);
    comp.confirmCancel(42);
    fixture.detectChanges();

    // Assert
    expect(comp.reservations()).toHaveLength(1);
    expect(cancellable).toBe(true);
    expect(reservationService.cancel).toHaveBeenCalledWith(42);
    expect(comp.successMessage()).toContain('#42');
  });

  it('should block cancellation for terminal statuses and already-started reservations using deterministic time', () => {
    // Arrange
    const startedConfirmed: IReservation = {
      ...futurePending,
      id: 43,
      status: 'CONFIRMED',
      startTime: '2026-12-10T13:00:00Z', // == FIXED_NOW
      endTime: '2026-12-10T14:00:00Z',
    };
    const cancelled: IReservation = { ...futurePending, id: 44, status: 'CANCELLED' };
    const rejected: IReservation = { ...futurePending, id: 45, status: 'REJECTED' };
    const completed: IReservation = { ...futurePending, id: 46, status: 'COMPLETED' };

    // Act & Assert
    expect(comp.canCancel(startedConfirmed)).toBe(false);
    expect(comp.canCancel(cancelled)).toBe(false);
    expect(comp.canCancel(rejected)).toBe(false);
    expect(comp.canCancel(completed)).toBe(false);
  });

  it('should display domain error when cancellation fails and reload when changing status filter', () => {
    // Arrange
    fixture.detectChanges();
    jest
      .spyOn(reservationService, 'cancel')
      .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.already.started' } })));

    // Act & Assert: cancellation error
    comp.confirmCancel(42);
    fixture.detectChanges();
    expect(comp.errorMessage()).toContain('horario de inicio ya comenzó');

    // Act & Assert: status filter triggers reload
    comp.onStatusFilterChange('CONFIRMED');
    fixture.detectChanges();
    expect(reservationService.queryMy).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'CONFIRMED' }));
  });
});
