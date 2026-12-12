import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';

import { ApplicationConfigService } from 'app/core/config/application-config.service';
import { createRequestOption } from 'app/core/request/request-util';
import { ISpaceAvailability } from 'app/features/spaces/space.model';
import { ICreateReservationRequest, IReservation, IReservationFilterParams } from './reservation.model';

@Injectable({ providedIn: 'root' })
export class ReservationService {
  private readonly http = inject(HttpClient);
  private readonly applicationConfigService = inject(ApplicationConfigService);

  private get resourceUrl(): string {
    return this.applicationConfigService.getEndpointFor('api/reservations');
  }

  create(request: ICreateReservationRequest): Observable<IReservation> {
    return this.http.post<IReservation>(this.resourceUrl, request);
  }

  queryMy(filters?: IReservationFilterParams): Observable<HttpResponse<IReservation[]>> {
    const options = createRequestOption(this.buildFilterMap(filters, false));
    return this.http.get<IReservation[]>(`${this.resourceUrl}/my`, { params: options, observe: 'response' });
  }

  queryAllAdmin(filters?: IReservationFilterParams): Observable<HttpResponse<IReservation[]>> {
    const options = createRequestOption(this.buildFilterMap(filters, true));
    return this.http.get<IReservation[]>(this.resourceUrl, { params: options, observe: 'response' });
  }

  find(id: number): Observable<IReservation> {
    return this.http.get<IReservation>(`${this.resourceUrl}/${id}`);
  }

  getAvailability(spaceId: number, from: string, to: string): Observable<ISpaceAvailability> {
    const params = new HttpParams().set('spaceId', String(spaceId)).set('from', from).set('to', to);
    return this.http.get<ISpaceAvailability>(`${this.resourceUrl}/availability`, { params });
  }

  cancel(id: number, reason?: string): Observable<IReservation> {
    const body = reason?.trim() ? { reason: reason.trim() } : {};
    return this.http.post<IReservation>(`${this.resourceUrl}/${id}/cancel`, body);
  }

  approve(id: number): Observable<IReservation> {
    return this.http.post<IReservation>(`${this.resourceUrl}/${id}/approve`, {});
  }

  reject(id: number, reason: string): Observable<IReservation> {
    return this.http.post<IReservation>(`${this.resourceUrl}/${id}/reject`, { reason: reason.trim() });
  }

  private buildFilterMap(filters: IReservationFilterParams | undefined, includeAdminFilters: boolean): Record<string, unknown> {
    const params: Record<string, unknown> = {};
    if (!filters) {
      return params;
    }
    if (includeAdminFilters && filters.spaceId != null) {
      params['spaceId'] = filters.spaceId;
    }
    if (includeAdminFilters && filters.userId != null) {
      params['userId'] = filters.userId;
    }
    if (filters.status) {
      params['status'] = filters.status;
    }
    if (filters.from) {
      params['from'] = filters.from;
    }
    if (filters.to) {
      params['to'] = filters.to;
    }
    if (filters.page != null) {
      params['page'] = filters.page;
    }
    if (filters.size != null) {
      params['size'] = filters.size;
    }
    if (filters.sort?.length) {
      params['sort'] = filters.sort;
    }
    return params;
  }
}
