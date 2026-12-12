import { expect, test } from '@playwright/test';

import { E2E_USERS, E2eApiHelper, getFutureArgentinaDate, uniqueCode } from '../fixtures/test-data';
import { AdminReservationsPage } from '../pages/admin-reservations.page';
import { AdminSpacesPage } from '../pages/admin-spaces.page';
import { LoginPage } from '../pages/login.page';
import { MyReservationsPage } from '../pages/my-reservations.page';
import { SpacesPage } from '../pages/spaces.page';

test.describe('Flujo completo de espacios y reservas (E2E-02 a E2E-06)', () => {
  test('E2E-02 — Administrador crea un espacio y queda disponible en el catálogo', async ({ page }) => {
    const code = uniqueCode('AULA');
    const name = `Aula E2E ${code}`;

    const loginPage = new LoginPage(page);
    const adminSpacesPage = new AdminSpacesPage(page);
    const spacesPage = new SpacesPage(page);

    await loginPage.login(E2E_USERS.admin);
    await adminSpacesPage.goto();
    await adminSpacesPage.createSpace({
      code,
      name,
      typeLabel: 'Aula',
      capacity: 45,
      location: 'Edificio Norte - Piso 2',
    });

    await expect(adminSpacesPage.spaceRow(code)).toBeVisible();
    await expect(adminSpacesPage.spaceRow(code)).toContainText(name);

    await spacesPage.goto();
    await spacesPage.filterBySearch(code);
    await expect(spacesPage.spaceCard(code)).toBeVisible();
    await expect(spacesPage.spaceCard(code)).toContainText('45 personas');
  });

  test('E2E-03 — Profesor solicita una reserva y nace en estado Pendiente', async ({ page, request }) => {
    const api = new E2eApiHelper(request);
    const code = uniqueCode('LAB');
    const space = await api.createSpaceAsAdmin({
      code,
      name: `Laboratorio Docente ${code}`,
      type: 'LABORATORY',
      professorOnly: true,
      requiresApproval: true,
    });

    const loginPage = new LoginPage(page);
    const spacesPage = new SpacesPage(page);
    const myReservationsPage = new MyReservationsPage(page);

    let createdReservationId: number | null = null;
    try {
      await loginPage.login(E2E_USERS.teacher);
      await spacesPage.goto();
      await spacesPage.filterBySearch(code);
      await spacesPage.openSpacePanel(code);

      const bookingDate = getFutureArgentinaDate(1);
      await spacesPage.submitReservation({
        date: bookingDate,
        startHour: 10,
        endHour: 12,
        purpose: 'Clase practica de sistemas distribuidos E2E-03',
      });

      await expect(spacesPage.successAlert()).toBeVisible();
      await expect(spacesPage.successAlert()).toContainText('Pendiente');
      const alertText = (await spacesPage.successAlert().textContent()) ?? '';
      const idMatch = alertText.match(/#(\d+)/);
      expect(idMatch).not.toBeNull();
      createdReservationId = Number(idMatch![1]);

      await myReservationsPage.goto();
      await expect(myReservationsPage.reservationCard(createdReservationId)).toBeVisible();
      await expect(myReservationsPage.reservationStatusBadge(createdReservationId)).toHaveText('Pendiente');
    } finally {
      if (createdReservationId !== null) {
        await api.cancelReservationIfActiveAsAdmin(createdReservationId);
      }
    }
  });

  test('E2E-04 — Administrador aprueba la solicitud y la franja queda Confirmada/Ocupada', async ({ page, request }) => {
    const api = new E2eApiHelper(request);
    const code = uniqueCode('APR');
    const space = await api.createSpaceAsAdmin({
      code,
      name: `Auditorio Aprobacion ${code}`,
      type: 'AUDITORIUM',
      professorOnly: true,
      requiresApproval: true,
    });
    const bookingDate = getFutureArgentinaDate(2);
    const pendingReservation = await api.createReservationAs('teacher', {
      spaceId: space.id,
      date: bookingDate,
      startHour: 14,
      endHour: 16,
      purpose: 'Seminario de arquitectura de software E2E-04',
    });

    try {
      const loginPage = new LoginPage(page);
      const adminReservationsPage = new AdminReservationsPage(page);
      const spacesPage = new SpacesPage(page);

      await loginPage.login(E2E_USERS.admin);
      await adminReservationsPage.goto();
      await expect(adminReservationsPage.row(pendingReservation.id)).toBeVisible();

      await adminReservationsPage.approveButton(pendingReservation.id).click();
      await expect(adminReservationsPage.successAlert()).toBeVisible();
      await expect(adminReservationsPage.successAlert()).toContainText(`#${pendingReservation.id}`);

      // Verificar estado Confirmada en el filtro administrativo
      await adminReservationsPage.selectStatusFilter('Confirmada');
      await expect(adminReservationsPage.row(pendingReservation.id)).toBeVisible();
      await expect(page.locator(`[data-cy="adminReservationStatus-${pendingReservation.id}"]`)).toHaveText('Confirmada');

      // Verificar en el mapa de disponibilidad que 14:00-15:00 y 15:00-16:00 figuran ocupados y 16:00-17:00 libre
      await spacesPage.goto();
      await spacesPage.filterBySearch(code);
      await spacesPage.openSpacePanel(code);
      const dateInput = page.getByLabel('Fecha');
      await dateInput.fill(bookingDate);
      await dateInput.dispatchEvent('change');
      await expect(page.locator('[data-cy="slot-14"]')).toContainText('Ocupado');
      await expect(page.locator('[data-cy="slot-15"]')).toContainText('Ocupado');
      await expect(page.locator('[data-cy="slot-16"]')).toContainText('Libre');
    } finally {
      await api.cancelReservationIfActiveAsAdmin(pendingReservation.id);
    }
  });

  test('E2E-05 — Se impide aprobar una reserva superpuesta con conflicto 409', async ({ page, request }) => {
    const api = new E2eApiHelper(request);
    const code = uniqueCode('OVLP');
    const space = await api.createSpaceAsAdmin({
      code,
      name: `Sala Conflicto ${code}`,
      type: 'STUDY_ROOM',
      professorOnly: false,
      requiresApproval: true,
    });
    const bookingDate = getFutureArgentinaDate(3);

    const res1 = await api.createReservationAs('student', {
      spaceId: space.id,
      date: bookingDate,
      startHour: 15,
      endHour: 17,
      purpose: 'Primera solicitud competidora E2E-05',
    });
    const res2 = await api.createReservationAs('teacher', {
      spaceId: space.id,
      date: bookingDate,
      startHour: 16,
      endHour: 18,
      purpose: 'Segunda solicitud superpuesta E2E-05',
    });

    try {
      const loginPage = new LoginPage(page);
      const adminReservationsPage = new AdminReservationsPage(page);

      await loginPage.login(E2E_USERS.admin);
      await adminReservationsPage.goto();

      // Aprobar la primera solicitud -> éxito
      await expect(adminReservationsPage.row(res1.id)).toBeVisible();
      await adminReservationsPage.approveButton(res1.id).click();
      await expect(adminReservationsPage.successAlert()).toContainText(`#${res1.id}`);

      // Intentar aprobar la segunda solicitud superpuesta -> error 409 de conflicto
      await expect(adminReservationsPage.row(res2.id)).toBeVisible();
      await adminReservationsPage.approveButton(res2.id).click();
      await expect(adminReservationsPage.errorAlert()).toBeVisible();
      await expect(adminReservationsPage.errorAlert()).toContainText('Conflicto de disponibilidad');
      await expect(page.locator(`[data-cy="adminReservationStatus-${res2.id}"]`)).toHaveText('Pendiente');
    } finally {
      await api.cancelReservationIfActiveAsAdmin(res1.id);
      await api.cancelReservationIfActiveAsAdmin(res2.id);
    }
  });

  test('E2E-06 — Usuario cancela una reserva propia y la reserva pasa a Cancelada', async ({ page, request }) => {
    const api = new E2eApiHelper(request);
    const code = uniqueCode('CANC');
    const space = await api.createSpaceAsAdmin({
      code,
      name: `Sala Cancelacion ${code}`,
      type: 'STUDY_ROOM',
      professorOnly: false,
    });
    const bookingDate = getFutureArgentinaDate(2);
    const ownReservation = await api.createReservationAs('student', {
      spaceId: space.id,
      date: bookingDate,
      startHour: 11,
      endHour: 12,
      purpose: 'Estudio individual cancelable E2E-06',
    });

    try {
      const loginPage = new LoginPage(page);
      const myReservationsPage = new MyReservationsPage(page);

      await loginPage.login(E2E_USERS.student);
      await myReservationsPage.goto();
      await expect(myReservationsPage.reservationCard(ownReservation.id)).toBeVisible();

      await myReservationsPage.cancelReservation(ownReservation.id);
      await expect(myReservationsPage.reservationStatusBadge(ownReservation.id)).toHaveText('Cancelada');
      await expect(myReservationsPage.cancelButton(ownReservation.id)).toHaveCount(0);
    } finally {
      await api.cancelReservationIfActiveAsAdmin(ownReservation.id);
    }
  });
});
