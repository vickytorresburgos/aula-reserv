import { expect, test } from '@playwright/test';

import { E2E_USERS, E2eApiHelper, getFutureArgentinaDate, uniqueCode } from '../fixtures/test-data';
import { LoginPage } from '../pages/login.page';
import { MyReservationsPage } from '../pages/my-reservations.page';

test.describe('Autenticación, RBAC y Anti-IDOR (E2E-01, E2E-07, E2E-08)', () => {
  test('E2E-01 — Inicio de sesión con credenciales inválidas y válidas por rol', async ({ page }) => {
    const loginPage = new LoginPage(page);

    // Intento con credenciales inválidas muestra alerta de error
    await loginPage.goto();
    await page.getByLabel('Usuario').fill('student');
    await page.getByLabel('Contraseña').fill('clave-incorrecta');
    await page.getByRole('button', { name: 'Iniciar sesión' }).click();
    await expect(page.locator('[data-cy="loginError"]')).toBeVisible();

    // Inicio de sesión válido como estudiante
    await loginPage.login(E2E_USERS.student);
    await expect(page.locator('#home-logged-message')).toContainText(E2E_USERS.student.username);
    await expect(page.getByRole('link', { name: 'Ir a Espacios' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Ver mis reservas' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Administrar espacios' })).toHaveCount(0);

    await loginPage.logout();

    // Inicio de sesión válido como administrador muestra accesos de administración
    await loginPage.login(E2E_USERS.admin);
    await expect(page.locator('#home-logged-message')).toContainText(E2E_USERS.admin.username);
    await expect(page.getByRole('link', { name: 'Administrar espacios' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Gestionar reservas' })).toBeVisible();
  });

  test('E2E-07 — Estudiante intenta acceder a rutas administrativas y es bloqueado', async ({ page, request }) => {
    const loginPage = new LoginPage(page);
    await loginPage.login(E2E_USERS.student);

    // No se muestran accesos administrativos en el menú ni en Home
    await expect(page.getByRole('link', { name: 'Administrar espacios' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: 'Gestionar reservas' })).toHaveCount(0);

    // Navegación directa a rutas administrativas redirige a /accessdenied
    for (const adminPath of ['/admin/spaces', '/admin/reservations', '/admin/user-management']) {
      await page.goto(adminPath);
      await expect(page).toHaveURL(/\/accessdenied$/);
    }

    // Confirmación en backend: intento directo de crear un espacio como estudiante retorna 403 Forbidden
    const api = new E2eApiHelper(request);
    const studentToken = await api.getJwtToken(E2E_USERS.student);
    const createSpaceResp = await request.post('/api/spaces', {
      headers: { Authorization: `Bearer ${studentToken}` },
      data: {
        code: uniqueCode('FORB'),
        name: 'Espacio no autorizado',
        type: 'CLASSROOM',
        location: 'Edificio Central',
        capacity: 20,
        status: 'AVAILABLE',
        professorOnly: false,
        requiresApproval: true,
      },
    });
    expect(createSpaceResp.status()).toBe(403);
  });

  test('E2E-08 — Usuario intenta consultar o modificar una reserva ajena (Anti-IDOR)', async ({ page, request }) => {
    const api = new E2eApiHelper(request);
    const space = await api.createSpaceAsAdmin({
      code: uniqueCode('IDOR'),
      name: 'Sala Aislamiento IDOR',
      type: 'STUDY_ROOM',
      professorOnly: false,
    });
    const reservationDate = getFutureArgentinaDate(2);
    const teacherReservation = await api.createReservationAs('teacher', {
      spaceId: space.id,
      date: reservationDate,
      startHour: 9,
      endHour: 10,
      purpose: 'Tutoria privada docente E2E-08',
    });

    try {
      // En la UI, el estudiante NO visualiza la reserva del docente en "Mis Reservas"
      const loginPage = new LoginPage(page);
      const myReservationsPage = new MyReservationsPage(page);
      await loginPage.login(E2E_USERS.student);
      await myReservationsPage.goto();
      await expect(myReservationsPage.reservationCard(teacherReservation.id)).toHaveCount(0);

      // Intentos directos del estudiante de consultar, cancelar o mutar por CRUD genérico la reserva ajena
      const studentToken = await api.getJwtToken(E2E_USERS.student);
      const authHeaders = { Authorization: `Bearer ${studentToken}` };

      const getResp = await request.get(`/api/reservations/${teacherReservation.id}`, { headers: authHeaders });
      expect(getResp.status()).toBe(403);

      const cancelResp = await request.post(`/api/reservations/${teacherReservation.id}/cancel`, { headers: authHeaders });
      expect(cancelResp.status()).toBe(403);

      const putResp = await request.put(`/api/reservations/${teacherReservation.id}`, {
        headers: authHeaders,
        data: { status: 'CONFIRMED' },
      });
      expect(putResp.status()).toBe(405);

      // Verificar que la reserva del docente sigue intacta en estado PENDING
      const teacherToken = await api.getJwtToken(E2E_USERS.teacher);
      const verifyResp = await request.get(`/api/reservations/${teacherReservation.id}`, {
        headers: { Authorization: `Bearer ${teacherToken}` },
      });
      expect(verifyResp.status()).toBe(200);
      const verifiedBody = (await verifyResp.json()) as { status: string; userLogin: string };
      expect(verifiedBody.status).toBe('PENDING');
      expect(verifiedBody.userLogin).toBe(E2E_USERS.teacher.username);
    } finally {
      await api.cancelReservationIfActiveAsAdmin(teacherReservation.id);
    }
  });
});
