import { Locator, Page, expect } from '@playwright/test';

export class AdminReservationsPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/admin/reservations');
    await expect(this.page.getByRole('heading', { name: 'Gestión global de reservas' })).toBeVisible();
  }

  async selectStatusFilter(label: string): Promise<void> {
    await this.page.getByLabel('Filtrar por estado').selectOption({ label });
  }

  row(id: number): Locator {
    return this.page.locator(`[data-cy="adminReservationRow-${id}"]`);
  }

  approveButton(id: number): Locator {
    return this.page.locator(`[data-cy="approveReservationBtn-${id}"]`);
  }

  rejectButton(id: number): Locator {
    return this.page.locator(`[data-cy="rejectReservationBtn-${id}"]`);
  }

  cancelButton(id: number): Locator {
    return this.page.locator(`[data-cy="adminCancelReservationBtn-${id}"]`);
  }

  successAlert(): Locator {
    return this.page.locator('[data-cy="adminReservationsSuccessAlert"]');
  }

  errorAlert(): Locator {
    return this.page.locator('[data-cy="adminReservationsErrorAlert"]');
  }
}
