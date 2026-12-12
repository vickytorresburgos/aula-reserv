import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';

import { ReservationService } from './reservation.service';
import { IReservation } from './reservation.model';

describe('ReservationService', () => {
  let service: ReservationService;
  let httpMock: HttpTestingController;

  const sampleReservation: IReservation = {
    id: 10,
    spaceId: 1,
    spaceCode: 'SALA-01',
    spaceName: 'Sala 1',
    spaceType: 'STUDY_ROOM',
    userId: 3,
    userLogin: 'student',
    startTime: '2026-12-11T13:00:00Z',
    endTime: '2026-12-11T14:00:00Z',
    status: 'PENDING',
    purpose: 'Estudio en grupo',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ReservationService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should create a reservation using scoped DTO without owner/status fields', () => {
    const payload = {
      spaceId: 1,
      startTime: '2026-12-11T13:00:00Z',
      endTime: '2026-12-11T14:00:00Z',
      purpose: 'Estudio en grupo',
    };
    service.create(payload).subscribe();

    const req = httpMock.expectOne('api/reservations');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(payload);
    req.flush(sampleReservation);
  });

  it('should call dedicated domain transition endpoints for approve, reject, and cancel', () => {
    service.approve(10).subscribe();
    const approveReq = httpMock.expectOne('api/reservations/10/approve');
    expect(approveReq.request.method).toBe('POST');
    approveReq.flush({ ...sampleReservation, status: 'CONFIRMED' });

    service.reject(10, 'Espacio asignado a examen').subscribe();
    const rejectReq = httpMock.expectOne('api/reservations/10/reject');
    expect(rejectReq.request.method).toBe('POST');
    expect(rejectReq.request.body).toEqual({ reason: 'Espacio asignado a examen' });
    rejectReq.flush({ ...sampleReservation, status: 'REJECTED' });

    service.cancel(10, 'Cambio de horario personal').subscribe();
    const cancelReq = httpMock.expectOne('api/reservations/10/cancel');
    expect(cancelReq.request.method).toBe('POST');
    expect(cancelReq.request.body).toEqual({ reason: 'Cambio de horario personal' });
    cancelReq.flush({ ...sampleReservation, status: 'CANCELLED' });
  });

  it('should query my reservations, admin reservations, and availability', () => {
    service.queryMy({ status: 'PENDING' }).subscribe();
    const myReq = httpMock.expectOne(r => r.url === 'api/reservations/my');
    expect(myReq.request.params.get('status')).toBe('PENDING');
    myReq.flush([sampleReservation]);

    service.queryAllAdmin({ status: 'CONFIRMED' }).subscribe();
    const adminReq = httpMock.expectOne(r => r.url === 'api/reservations');
    expect(adminReq.request.params.get('status')).toBe('CONFIRMED');
    adminReq.flush([sampleReservation]);

    service.getAvailability(1, '2026-12-11T11:00:00Z', '2026-12-12T00:00:00Z').subscribe();
    const availReq = httpMock.expectOne(r => r.url === 'api/reservations/availability');
    expect(availReq.request.params.get('spaceId')).toBe('1');
    availReq.flush({
      spaceId: 1,
      spaceCode: 'SALA-01',
      spaceName: 'Sala 1',
      from: '2026-12-11T11:00:00Z',
      to: '2026-12-12T00:00:00Z',
      occupiedSlots: [],
    });
  });
});
