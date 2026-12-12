import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';

import { SpaceService } from './space.service';
import { ISpace } from './space.model';

describe('SpaceService', () => {
  let service: SpaceService;
  let httpMock: HttpTestingController;

  const sampleSpace: ISpace = {
    id: 1,
    code: 'AULA-101',
    name: 'Aula 101',
    type: 'CLASSROOM',
    location: 'Edificio A',
    capacity: 40,
    status: 'AVAILABLE',
    professorOnly: false,
    requiresApproval: true,
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(SpaceService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should query spaces with filters', () => {
    let result: ISpace[] | null = null;
    service.query({ search: 'AULA', type: 'CLASSROOM', minCapacity: 20 }).subscribe(res => (result = res.body));

    const req = httpMock.expectOne(r => r.url === 'api/spaces');
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('search')).toBe('AULA');
    expect(req.request.params.get('type')).toBe('CLASSROOM');
    expect(req.request.params.get('minCapacity')).toBe('20');
    req.flush([sampleSpace]);

    expect(result).toEqual([sampleSpace]);
  });

  it('should create, update status via PATCH, and delete a space', () => {
    service.create(sampleSpace).subscribe();
    const createReq = httpMock.expectOne('api/spaces');
    expect(createReq.request.method).toBe('POST');
    createReq.flush(sampleSpace);

    service.updateStatus(1, 'MAINTENANCE').subscribe();
    const patchReq = httpMock.expectOne('api/spaces/1/status');
    expect(patchReq.request.method).toBe('PATCH');
    expect(patchReq.request.body).toEqual({ status: 'MAINTENANCE' });
    patchReq.flush({ ...sampleSpace, status: 'MAINTENANCE' });

    service.delete(1).subscribe();
    const delReq = httpMock.expectOne('api/spaces/1');
    expect(delReq.request.method).toBe('DELETE');
    delReq.flush(null);
  });
});
