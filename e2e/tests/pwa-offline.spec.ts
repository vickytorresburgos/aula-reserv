import { Page, expect, test } from '@playwright/test';

import { E2E_USERS, E2eApiHelper, getFutureArgentinaDate, uniqueCode } from '../fixtures/test-data';
import { AdminReservationsPage } from '../pages/admin-reservations.page';
import { AdminSpacesPage } from '../pages/admin-spaces.page';
import { LoginPage } from '../pages/login.page';
import { MyReservationsPage } from '../pages/my-reservations.page';
import { SpacesPage } from '../pages/spaces.page';

async function waitForActiveServiceWorker(page: Page): Promise<void> {
  await page.waitForFunction(
    async () => {
      if (!('serviceWorker' in navigator)) {
        return false;
      }
      const reg = await navigator.serviceWorker.getRegistration('/');
      return Boolean(reg?.active && reg.active.state === 'activated' && reg.active.scriptURL.endsWith('/ngsw-worker.js'));
    },
    undefined,
    { timeout: 45_000 },
  );

  // Reload once so the active Service Worker controls this client and serves the App Shell offline
  const isControlled = await page.evaluate(() => Boolean(navigator.serviceWorker.controller));
  if (!isControlled) {
    await page.reload({ waitUntil: 'domcontentloaded' });
    await page.waitForFunction(() => Boolean(navigator.serviceWorker.controller), undefined, { timeout: 20_000 });
  }
}

test.describe('Capacidades PWA y seguridad offline sobre build de producción (E2E-09, E2E-10)', () => {
  test('E2E-09 — Consulta offline del catálogo descargado sin presentar disponibilidad desactualizada como vigente', async ({
    page,
    context,
    request,
  }) => {
    const api = new E2eApiHelper(request);
    const code = uniqueCode('PWA');
    await api.createSpaceAsAdmin({
      code,
      name: `Aula Offline ${code}`,
      type: 'CLASSROOM',
      location: 'Edificio Central - PB',
      capacity: 35,
    });

    const loginPage = new LoginPage(page);
    const spacesPage = new SpacesPage(page);

    try {
      // 1. Verificar manifest y registro efectivo del Service Worker de producción
      await loginPage.login(E2E_USERS.student);
      await waitForActiveServiceWorker(page);

      const manifestResp = await request.get('/manifest.webmanifest');
      expect(manifestResp.status()).toBe(200);
      expect(manifestResp.headers()['content-type']).toContain('application/manifest+json');

      // 2. Descargar catálogo de espacios online y verificar timestamp + ausencia de /api/** en Cache Storage
      await spacesPage.goto();
      await expect(spacesPage.spaceCard(code)).toBeVisible();
      await expect(spacesPage.lastUpdatedIndicator()).toBeVisible();

      const cachedApiUrls = await page.evaluate(async () => {
        const names = await caches.keys();
        const found: string[] = [];
        for (const name of names) {
          const cache = await caches.open(name);
          const keys = await cache.keys();
          for (const req of keys) {
            if (req.url.includes('/api/')) {
              found.push(req.url);
            }
          }
        }
        return found;
      });
      expect(cachedApiUrls).toEqual([]);

      // 3. Simular pérdida real de conexión y recargar la PWA completamente offline
      await context.setOffline(true);
      await expect(page.locator('[data-cy="offlineBanner"]')).toBeVisible();
      await expect(page.locator('[data-cy="connectionStatusBadge"]')).toHaveText('Sin conexión');

      await page.reload({ waitUntil: 'domcontentloaded' });

      // 4. Comprobar App Shell offline, catálogo previamente descargado, última actualización y filtrado local
      await expect(page.locator('[data-cy="offlineBanner"]')).toBeVisible();
      await expect(spacesPage.offlineCatalogNotice()).toBeVisible();
      await expect(spacesPage.lastUpdatedIndicator()).toBeVisible();
      await expect(spacesPage.spaceCard(code)).toBeVisible();

      await spacesPage.filterBySearch(code);
      await expect(spacesPage.spaceCard(code)).toBeVisible();

      // 5. Seleccionar espacio offline: NO debe mostrar bloques de disponibilidad obsoletos como vigentes
      await spacesPage.openSpacePanel(code);
      await expect(spacesPage.offlineAvailabilityWarning()).toBeVisible();
      await expect(spacesPage.offlineAvailabilityWarning()).toContainText('no se muestra disponibilidad desactualizada como vigente');
      await expect(spacesPage.liveAvailabilitySlots()).toHaveCount(0);
      await expect(spacesPage.submitReservationButton()).toBeDisabled();
    } finally {
      await context.setOffline(false);
    }
  });

  test('E2E-10 — Operaciones de escritura deshabilitadas sin conexión (crear, cancelar, aprobar, rechazar, gestionar espacios)', async ({
    page,
    context,
    request,
  }) => {
    const api = new E2eApiHelper(request);
    const code = uniqueCode('OFFW');
    const space = await api.createSpaceAsAdmin({
      code,
      name: `Sala Escritura Offline ${code}`,
      type: 'CLASSROOM',
      professorOnly: false,
    });
    const bookingDate = getFutureArgentinaDate(2);
    const reservation = await api.createReservationAs('admin', {
      spaceId: space.id,
      date: bookingDate,
      startHour: 13,
      endHour: 14,
      purpose: 'Reserva para verificar bloqueo offline E2E-10',
    });

    const loginPage = new LoginPage(page);
    const spacesPage = new SpacesPage(page);
    const myReservationsPage = new MyReservationsPage(page);
    const adminReservationsPage = new AdminReservationsPage(page);
    const adminSpacesPage = new AdminSpacesPage(page);

    try {
      await loginPage.login(E2E_USERS.admin);
      await waitForActiveServiceWorker(page);

      // A. Creación de reservas deshabilitada offline en /spaces
      await spacesPage.goto();
      await spacesPage.openSpacePanel(code);
      await context.setOffline(true);
      await expect(page.locator('[data-cy="offlineBanner"]')).toBeVisible();
      await expect(spacesPage.submitReservationButton()).toBeDisabled();

      // B. Cancelación propia deshabilitada offline en /reservations/my
      await context.setOffline(false);
      await myReservationsPage.goto();
      await expect(myReservationsPage.cancelButton(reservation.id)).toBeEnabled();
      await context.setOffline(true);
      await expect(myReservationsPage.cancelButton(reservation.id)).toBeDisabled();

      // C. Aprobación, rechazo y cancelación administrativa deshabilitados offline en /admin/reservations
      await context.setOffline(false);
      await adminReservationsPage.goto();
      await expect(adminReservationsPage.approveButton(reservation.id)).toBeEnabled();
      await context.setOffline(true);
      await expect(adminReservationsPage.approveButton(reservation.id)).toBeDisabled();
      await expect(adminReservationsPage.rejectButton(reservation.id)).toBeDisabled();
      await expect(adminReservationsPage.cancelButton(reservation.id)).toBeDisabled();

      // D. Alta, edición, cambio de estado y baja de espacios deshabilitados offline en /admin/spaces
      await context.setOffline(false);
      await adminSpacesPage.goto();
      await expect(adminSpacesPage.spaceRow(code)).toBeVisible();
      await context.setOffline(true);
      await expect(adminSpacesPage.saveButton()).toBeDisabled();
      await expect(page.locator(`[data-cy="editSpaceBtn-${code}"]`)).toBeDisabled();
      await expect(page.locator(`[data-cy="setMaintenanceBtn-${code}"]`)).toBeDisabled();
      await expect(page.locator(`[data-cy="deleteSpaceBtn-${code}"]`)).toBeDisabled();
    } finally {
      await context.setOffline(false);
      await api.cancelReservationIfActiveAsAdmin(reservation.id);
    }
  });
});
