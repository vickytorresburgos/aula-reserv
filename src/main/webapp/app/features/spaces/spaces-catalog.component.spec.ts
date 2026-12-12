import { ComponentFixture, TestBed, waitForAsync } from '@angular/core/testing';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { advanceTo, clear } from 'jest-date-mock';
import { TranslateModule } from '@ngx-translate/core';
import { FaIconLibrary } from '@fortawesome/angular-fontawesome';

import { fontAwesomeIcons } from 'app/config/font-awesome-icons';
import { ReservationService } from 'app/features/reservations/reservation.service';
import { ISpace } from './space.model';
import { SpaceService } from './space.service';
import SpacesCatalogComponent from './spaces-catalog.component';

describe('SpacesCatalogComponent', () => {
  const FIXED_NOW = new Date('2026-12-10T13:00:00Z'); // 2026-12-10 10:00 AR

  let comp: SpacesCatalogComponent;
  let fixture: ComponentFixture<SpacesCatalogComponent>;
  let spaceService: SpaceService;
  let reservationService: ReservationService;

  const sampleSpace: ISpace = {
    id: 1,
    code: 'SALA-01',
    name: 'Sala de Estudio 1',
    type: 'STUDY_ROOM',
    location: 'Biblioteca',
    capacity: 12,
    status: 'AVAILABLE',
    professorOnly: false,
    requiresApproval: true,
  };

  beforeEach(waitForAsync(() => {
    TestBed.configureTestingModule({
      imports: [SpacesCatalogComponent, TranslateModule.forRoot()],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
  }));

  beforeEach(() => {
    advanceTo(FIXED_NOW);
    TestBed.inject(FaIconLibrary).addIcons(...fontAwesomeIcons);
    fixture = TestBed.createComponent(SpacesCatalogComponent);
    comp = fixture.componentInstance;
    spaceService = TestBed.inject(SpaceService);
    reservationService = TestBed.inject(ReservationService);

    jest.spyOn(spaceService, 'query').mockReturnValue(of(new HttpResponse({ body: [sampleSpace] })));
    jest.spyOn(reservationService, 'getAvailability').mockReturnValue(
      of({
        spaceId: 1,
        spaceCode: 'SALA-01',
        spaceName: 'Sala de Estudio 1',
        from: '2026-12-11T11:00:00Z',
        to: '2026-12-12T00:00:00Z',
        occupiedSlots: [{ startTime: '2026-12-11T13:00:00Z', endTime: '2026-12-11T14:00:00Z', status: 'CONFIRMED' }],
      }),
    );
  });

  afterEach(() => {
    clear();
  });

  it('should load spaces on init and compute occupied hourly slots accurately (semi-open [10:00, 11:00))', () => {
    // Arrange & Act
    fixture.detectChanges();
    comp.selectSpace(sampleSpace);
    comp.reservationForm.patchValue({ date: '2026-12-11' });
    fixture.detectChanges();

    // Assert
    expect(comp.spaces()).toHaveLength(1);
    expect(comp.selectedSpace()?.code).toBe('SALA-01');
    expect(reservationService.getAvailability).toHaveBeenCalled();
    expect(comp.hourlySlots().find(s => s.hour === 10)?.occupied).toBe(true); // 13:00Z-14:00Z == 10:00-11:00 AR
    expect(comp.hourlySlots().find(s => s.hour === 11)?.occupied).toBe(false); // Contiguous 11:00-12:00 AR is FREE
  });

  it('should validate time order and purpose length, and display 409 conflict and 403 professor-only errors', () => {
    // Arrange
    fixture.detectChanges();
    comp.selectSpace(sampleSpace);

    // Act & Assert: invalid time order & short purpose
    comp.reservationForm.patchValue({ date: '2026-12-11', startHour: 14, endHour: 13, purpose: 'abc' });
    expect(comp.reservationForm.invalid).toBe(true);
    expect(comp.reservationForm.errors?.invalidTimeOrder).toBe(true);
    expect(comp.reservationForm.controls.purpose.errors?.minlength).toBeTruthy();

    // Act & Assert: 409 conflict
    const createSpy = jest
      .spyOn(reservationService, 'create')
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'reservation.overlap' } })))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403, error: { errorKey: 'space.professor.only' } })));

    comp.reservationForm.patchValue({ date: '2026-12-11', startHour: 10, endHour: 11, purpose: 'Estudio grupal' });
    comp.submitReservation();
    fixture.detectChanges();
    expect(comp.reservationError()).toContain('Conflicto de disponibilidad');

    // Act & Assert: 403 professor-only
    comp.submitReservation();
    fixture.detectChanges();
    expect(comp.reservationError()).toContain('docentes y administradores');
    expect(createSpy).toHaveBeenCalledTimes(2);
  });

  it('should create reservation as PENDING without sending owner/status and show confirmation banner', () => {
    // Arrange
    fixture.detectChanges();
    comp.selectSpace(sampleSpace);
    const createSpy = jest.spyOn(reservationService, 'create').mockReturnValue(
      of({
        id: 101,
        spaceId: 1,
        spaceCode: 'SALA-01',
        spaceName: 'Sala de Estudio 1',
        spaceType: 'STUDY_ROOM',
        userId: 3,
        userLogin: 'student',
        startTime: '2026-12-11T14:00:00Z',
        endTime: '2026-12-11T16:00:00Z',
        status: 'PENDING',
        purpose: 'Trabajo practico grupal',
      }),
    );

    // Act
    comp.reservationForm.patchValue({ date: '2026-12-11', startHour: 11, endHour: 13, purpose: 'Trabajo practico grupal' });
    comp.submitReservation();
    fixture.detectChanges();

    // Assert
    expect(createSpy).toHaveBeenCalledWith({
      spaceId: 1,
      startTime: '2026-12-11T14:00:00.000Z',
      endTime: '2026-12-11T16:00:00.000Z',
      purpose: 'Trabajo practico grupal',
    });
    expect(comp.reservationSuccess()).toContain('#101');
    expect(comp.reservationError()).toBeNull();
  });

  it('should serve downloaded catalog offline, hide live availability slots, and block reservation creation', () => {
    // Arrange: first load online to persist catalog
    fixture.detectChanges();
    expect(comp.catalogLastUpdatedLabel()).toBeTruthy();

    // Act: go offline and reload spaces + select space
    window.dispatchEvent(new Event('offline'));
    comp.loadSpaces();
    comp.selectSpace(sampleSpace);
    fixture.detectChanges();

    // Assert: offline catalog displayed, availability NOT fetched, warning visible, submission blocked
    expect(comp.usingOfflineCatalog()).toBe(true);
    expect(comp.spaces()).toHaveLength(1);
    expect(reservationService.getAvailability).not.toHaveBeenCalled();
    expect(fixture.nativeElement.querySelector('[data-cy="offlineAvailabilityWarning"]')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('[data-cy="availabilitySlots"]')).toBeNull();

    const createSpy = jest.spyOn(reservationService, 'create');
    comp.reservationForm.patchValue({ date: '2026-12-11', startHour: 11, endHour: 13, purpose: 'Intento sin conexion' });
    comp.submitReservation();
    expect(createSpy).not.toHaveBeenCalled();
    expect(comp.reservationError()).toContain('Sin conexión');

    // Cleanup back to online
    window.dispatchEvent(new Event('online'));
  });
});
