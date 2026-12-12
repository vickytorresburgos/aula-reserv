import { Locator, Page, expect } from '@playwright/test';

export class MyReservationsPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/reservations/my');
    await expect(this.page.getByRole('heading', { name: 'Mis Reservas' })).toBeVisible();
  }

  reservationCard(id: number): Locator {
    return this.page.locator(`[data-cy="myReservationCard-${id}"]`);
  }

  reservationStatusBadge(id: number): Locator {
    return this.page.locator(`[data-cy="reservationStatus-${id}"]`);
  }

  cancelButton(id: number): Locator {
    return this.page.locator(`[data-cy="cancelReservationBtn-${id}"]`);
  }

  async cancelReservation(id: number): Promise<void> {
    await this.cancelButton(id).click();
    await this.page.locator(`[data-cy="confirmCancelBtn-${id}"]`).click();
    await expect(this.page.locator('[data-cy="myReservationsSuccessAlert"]')).toBeVisible();
  }
}
