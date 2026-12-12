import { ComponentFixture, TestBed, waitForAsync } from '@angular/core/testing';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { of, throwError } from 'rxjs';
import { TranslateModule } from '@ngx-translate/core';
import { FaIconLibrary } from '@fortawesome/angular-fontawesome';

import { fontAwesomeIcons } from 'app/config/font-awesome-icons';
import { IReservation } from 'app/features/reservations/reservation.model';
import { ReservationService } from 'app/features/reservations/reservation.service';
import AdminReservationsComponent from './admin-reservations.component';

describe('AdminReservationsComponent', () => {
  let comp: AdminReservationsComponent;
  let fixture: ComponentFixture<AdminReservationsComponent>;
  let reservationService: ReservationService;

  const pendingReservation: IReservation = {
    id: 55,
    spaceId: 2,
    spaceCode: 'AUD-01',
    spaceName: 'Auditorio 1',
    spaceType: 'AUDITORIUM',
    userId: 2,
    userLogin: 'teacher',
    startTime: '2026-12-12T17:00:00Z',
    endTime: '2026-12-12T19:00:00Z',
    status: 'PENDING',
    purpose: 'Conferencia de sistemas',
  };

  beforeEach(waitForAsync(() => {
    TestBed.configureTestingModule({
      imports: [AdminReservationsComponent, TranslateModule.forRoot()],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  }));

  beforeEach(() => {
    TestBed.inject(FaIconLibrary).addIcons(...fontAwesomeIcons);
    fixture = TestBed.createComponent(AdminReservationsComponent);
    comp = fixture.componentInstance;
    reservationService = TestBed.inject(ReservationService);
    jest.spyOn(reservationService, 'queryAllAdmin').mockReturnValue(of(new HttpResponse({ body: [pendingReservation] })));
  });

  it('should approve PENDING reservation and show conflict message on 409 overlap', () => {
    // Arrange
    fixture.detectChanges();
    const approveSpy = jest
      .spyOn(reservationService, 'approve')
      .mockReturnValueOnce(of({ ...pendingReservation, status: 'CONFIRMED' }))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.overlap' } })));

    // Act & Assert: 200 OK
    comp.approve(pendingReservation);
    expect(approveSpy).toHaveBeenCalledWith(55);
    expect(comp.successMessage()).toContain('#55');

    // Act & Assert: 409 Conflict
    comp.approve(pendingReservation);
    expect(comp.errorMessage()).toContain('Conflicto de disponibilidad');
  });

  it('should require at least 10 characters when rejecting or administratively cancelling a reservation', () => {
    // Arrange
    fixture.detectChanges();
    comp.openReasonAction(55, 'REJECT');
    comp.reasonForm.patchValue({ reason: 'corto' });
    expect(comp.reasonForm.invalid).toBe(true);

    const rejectSpy = jest.spyOn(reservationService, 'reject').mockReturnValue(of({ ...pendingReservation, status: 'REJECTED' }));
    const cancelSpy = jest.spyOn(reservationService, 'cancel').mockReturnValue(of({ ...pendingReservation, status: 'CANCELLED' }));

    // Act & Assert: reject with valid reason
    comp.reasonForm.patchValue({ reason: 'Auditorio reservado para acto institucional' });
    comp.submitReasonAction();
    expect(rejectSpy).toHaveBeenCalledWith(55, 'Auditorio reservado para acto institucional');
    expect(comp.successMessage()).toContain('rechazada');

    // Act & Assert: admin cancel with valid reason (RN-16)
    comp.openReasonAction(55, 'CANCEL');
    comp.reasonForm.patchValue({ reason: 'Corte programado de suministro electrico' });
    comp.submitReasonAction();
    expect(cancelSpy).toHaveBeenCalledWith(55, 'Corte programado de suministro electrico');
    expect(comp.successMessage()).toContain('cancelada');
  });

  it('should reload global list when switching status filter', () => {
    // Arrange
    fixture.detectChanges();

    // Act
    comp.onStatusFilterChange('CONFIRMED');

    // Assert
    expect(reservationService.queryAllAdmin).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'CONFIRMED' }));
  });
});
