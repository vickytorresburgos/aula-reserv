import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';

import { ApplicationConfigService } from 'app/core/config/application-config.service';
import { createRequestOption } from 'app/core/request/request-util';
import { ISpace, ISpaceAvailability, ISpaceFilterParams, SpaceStatus } from './space.model';

@Injectable({ providedIn: 'root' })
export class SpaceService {
  private readonly http = inject(HttpClient);
  private readonly applicationConfigService = inject(ApplicationConfigService);

  private get resourceUrl(): string {
    return this.applicationConfigService.getEndpointFor('api/spaces');
  }

  query(filters?: ISpaceFilterParams): Observable<HttpResponse<ISpace[]>> {
    const cleanParams: Record<string, unknown> = {};
    if (filters) {
      if (filters.type) {
        cleanParams['type'] = filters.type;
      }
      if (filters.minCapacity != null && filters.minCapacity > 0) {
        cleanParams['minCapacity'] = filters.minCapacity;
      }
      if (filters.location?.trim()) {
        cleanParams['location'] = filters.location.trim();
      }
      if (filters.search?.trim()) {
        cleanParams['search'] = filters.search.trim();
      }
      if (filters.status) {
        cleanParams['status'] = filters.status;
      }
      if (filters.availableFrom && filters.availableTo) {
        cleanParams['availableFrom'] = filters.availableFrom;
        cleanParams['availableTo'] = filters.availableTo;
      }
      if (filters.page != null) {
        cleanParams['page'] = filters.page;
      }
      if (filters.size != null) {
        cleanParams['size'] = filters.size;
      }
      if (filters.sort?.length) {
        cleanParams['sort'] = filters.sort;
      }
    }
    const options = createRequestOption(cleanParams);
    return this.http.get<ISpace[]>(this.resourceUrl, { params: options, observe: 'response' });
  }

  find(id: number): Observable<ISpace> {
    return this.http.get<ISpace>(`${this.resourceUrl}/${id}`);
  }

  getAvailability(spaceId: number, from: string, to: string): Observable<ISpaceAvailability> {
    const params = new HttpParams().set('from', from).set('to', to);
    return this.http.get<ISpaceAvailability>(`${this.resourceUrl}/${spaceId}/availability`, { params });
  }

  create(space: ISpace): Observable<ISpace> {
    return this.http.post<ISpace>(this.resourceUrl, space);
  }

  update(id: number, space: ISpace): Observable<ISpace> {
    return this.http.put<ISpace>(`${this.resourceUrl}/${id}`, space);
  }

  updateStatus(id: number, status: SpaceStatus): Observable<ISpace> {
    return this.http.patch<ISpace>(`${this.resourceUrl}/${id}/status`, { status });
  }

  delete(id: number): Observable<unknown> {
    return this.http.delete(`${this.resourceUrl}/${id}`);
  }
}
