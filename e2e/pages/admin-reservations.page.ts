import { Locator, Page, expect } from '@playwright/test';

export class AdminReservationsPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/admin/reservations');
    await expect(this.page.getByTestId('adminReservationsHeading')).toBeVisible();
  }

  async selectStatusFilter(status: '' | 'PENDING' | 'CONFIRMED' | 'REJECTED' | 'CANCELLED' | 'COMPLETED'): Promise<void> {
    await this.page.getByTestId('adminReservationsStatusFilter').selectOption(status);
  }

  row(id: number): Locator {
    return this.page.getByTestId(`adminReservationRow-${id}`);
  }

  statusBadge(id: number): Locator {
    return this.page.getByTestId(`adminReservationStatus-${id}`);
  }

  approveButton(id: number): Locator {
    return this.page.getByTestId(`approveReservationBtn-${id}`);
  }

  rejectButton(id: number): Locator {
    return this.page.getByTestId(`rejectReservationBtn-${id}`);
  }

  cancelButton(id: number): Locator {
    return this.page.getByTestId(`adminCancelReservationBtn-${id}`);
  }

  successAlert(): Locator {
    return this.page.getByTestId('adminReservationsSuccessAlert');
  }

  errorAlert(): Locator {
    return this.page.getByTestId('adminReservationsErrorAlert');
  }
}
