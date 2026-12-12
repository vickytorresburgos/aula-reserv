import { APIRequestContext, expect } from '@playwright/test';

export interface RoleCredentials {
  username: string;
  password: string;
}

export const E2E_USERS: Record<'admin' | 'teacher' | 'student', RoleCredentials> = {
  admin: {
    username: process.env.E2E_ADMIN_USER ?? 'admin',
    password: process.env.E2E_ADMIN_PASSWORD ?? 'admin',
  },
  teacher: {
    username: process.env.E2E_TEACHER_USER ?? 'teacher',
    password: process.env.E2E_TEACHER_PASSWORD ?? 'user',
  },
  student: {
    username: process.env.E2E_STUDENT_USER ?? 'student',
    password: process.env.E2E_STUDENT_PASSWORD ?? 'user',
  },
};

export interface CreatedSpace {
  id: number;
  code: string;
  name: string;
}

export interface CreatedReservation {
  id: number;
  spaceId: number;
  spaceCode: string;
  userLogin: string;
  status: string;
  startTime: string;
  endTime: string;
}

export function uniqueCode(prefix: string): string {
  const rand = Math.random().toString(36).slice(2, 7).toUpperCase();
  return `${prefix}-${rand}`;
}

/**
 * Computes YYYY-MM-DD for `daysAhead` in America/Argentina/Buenos_Aires (UTC-3, no DST)
 * so all E2E tests remain deterministic regardless of host timezone or hour of day.
 */
export function getFutureArgentinaDate(daysAhead = 1): string {
  const now = new Date();
  const arMs = now.getTime() - 3 * 60 * 60 * 1000 + daysAhead * 24 * 60 * 60 * 1000;
  const arDate = new Date(arMs);
  const year = arDate.getUTCFullYear();
  const month = String(arDate.getUTCMonth() + 1).padStart(2, '0');
  const day = String(arDate.getUTCDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

/**
 * Converts an institutional Argentina local hour (08..21) on `dateStr` (YYYY-MM-DD)
 * into an ISO-8601 UTC Instant string (Argentina is fixed UTC-03:00).
 */
export function argentinaHourToUtcIso(dateStr: string, hour: number): string {
  const padded = String(hour).padStart(2, '0');
  return new Date(`${dateStr}T${padded}:00:00-03:00`).toISOString();
}

export class E2eApiHelper {
  constructor(private readonly request: APIRequestContext) {}

  async getJwtToken(creds: RoleCredentials): Promise<string> {
    const response = await this.request.post('/api/authenticate', {
      data: {
        username: creds.username,
        password: creds.password,
        rememberMe: false,
      },
    });
    expect(response.status()).toBe(200);
    const body = (await response.json()) as { id_token: string };
    return body.id_token;
  }

  async createSpaceAsAdmin(input: {
    code: string;
    name: string;
    type?: 'CLASSROOM' | 'LABORATORY' | 'STUDY_ROOM' | 'AUDITORIUM';
    location?: string;
    capacity?: number;
    professorOnly?: boolean;
    requiresApproval?: boolean;
  }): Promise<CreatedSpace> {
    const token = await this.getJwtToken(E2E_USERS.admin);
    const response = await this.request.post('/api/spaces', {
      headers: { Authorization: `Bearer ${token}` },
      data: {
        code: input.code,
        name: input.name,
        type: input.type ?? 'CLASSROOM',
        location: input.location ?? 'Edificio Central - Piso 1',
        capacity: input.capacity ?? 40,
        status: 'AVAILABLE',
        description: 'Espacio aislado de prueba E2E',
        professorOnly: input.professorOnly ?? false,
        requiresApproval: input.requiresApproval ?? true,
      },
    });
    expect(response.status()).toBe(201);
    return (await response.json()) as CreatedSpace;
  }

  async createReservationAs(
    role: 'admin' | 'teacher' | 'student',
    input: { spaceId: number; date: string; startHour: number; endHour: number; purpose: string },
  ): Promise<CreatedReservation> {
    const token = await this.getJwtToken(E2E_USERS[role]);
    const response = await this.request.post('/api/reservations', {
      headers: { Authorization: `Bearer ${token}` },
      data: {
        spaceId: input.spaceId,
        startTime: argentinaHourToUtcIso(input.date, input.startHour),
        endTime: argentinaHourToUtcIso(input.date, input.endHour),
        purpose: input.purpose,
      },
    });
    expect(response.status()).toBe(201);
    return (await response.json()) as CreatedReservation;
  }

  async cancelReservationIfActiveAsAdmin(reservationId: number): Promise<void> {
    const token = await this.getJwtToken(E2E_USERS.admin);
    await this.request.post(`/api/reservations/${reservationId}/cancel`, {
      headers: { Authorization: `Bearer ${token}` },
      data: { reason: 'Limpieza automatica de aislamiento de prueba E2E' },
    });
  }
}
