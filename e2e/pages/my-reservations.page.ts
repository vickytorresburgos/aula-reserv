import { Locator, Page, expect } from '@playwright/test';

export class MyReservationsPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/reservations/my');
    await expect(this.page.getByTestId('myReservationsHeading')).toBeVisible();
  }

  reservationCard(id: number): Locator {
    return this.page.getByTestId(`myReservationCard-${id}`);
  }

  reservationStatusBadge(id: number): Locator {
    return this.page.getByTestId(`reservationStatus-${id}`);
  }

  cancelButton(id: number): Locator {
    return this.page.getByTestId(`cancelReservationBtn-${id}`);
  }

  async cancelReservation(id: number): Promise<void> {
    await this.cancelButton(id).click();
    await this.page.getByTestId(`confirmCancelBtn-${id}`).click();
    await expect(this.page.getByTestId('myReservationsSuccessAlert')).toBeVisible();
  }
}
