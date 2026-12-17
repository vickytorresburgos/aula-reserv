import { Locator, Page, expect } from '@playwright/test';

export class SpacesPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/spaces');
    await expect(this.page.getByTestId('spacesHeading')).toBeVisible();
  }

  async filterBySearch(query: string): Promise<void> {
    await this.page.getByTestId('spaceFilterSearch').fill(query);
    await this.page.getByTestId('spaceFilterSubmit').click();
  }

  spaceCard(code: string): Locator {
    return this.page.getByTestId(`spaceCard-${code}`);
  }

  async openSpacePanel(code: string): Promise<void> {
    const card = this.spaceCard(code);
    await expect(card).toBeVisible();
    await this.page.getByTestId(`selectSpaceBtn-${code}`).click();
    await expect(this.page.getByTestId('reservationPanel')).toBeVisible();
  }

  async selectReservationDate(date: string): Promise<void> {
    const dateInput = this.page.getByTestId('reservationDate');
    await dateInput.fill(date);
    await dateInput.dispatchEvent('change');
  }

  async submitReservation(input: { date: string; startHour: number; endHour: number; purpose: string }): Promise<void> {
    await this.selectReservationDate(input.date);

    const startLabel = `${String(input.startHour).padStart(2, '0')}:00`;
    const endLabel = `${String(input.endHour).padStart(2, '0')}:00`;
    await this.page.getByTestId('reservationStartHour').selectOption({ label: startLabel });
    await this.page.getByTestId('reservationEndHour').selectOption({ label: endLabel });
    await this.page.getByTestId('reservationPurpose').fill(input.purpose);
    await this.page.getByTestId('submitReservationBtn').click();
  }

  slotBadge(hour: number): Locator {
    return this.page.getByTestId(`slot-${hour}`);
  }

  successAlert(): Locator {
    return this.page.getByTestId('reservationSuccessAlert');
  }

  lastUpdatedIndicator(): Locator {
    return this.page.getByTestId('catalogLastUpdated');
  }

  offlineCatalogNotice(): Locator {
    return this.page.getByTestId('offlineCatalogNotice');
  }

  offlineAvailabilityWarning(): Locator {
    return this.page.getByTestId('offlineAvailabilityWarning');
  }

  liveAvailabilitySlots(): Locator {
    return this.page.getByTestId('availabilitySlots');
  }

  submitReservationButton(): Locator {
    return this.page.getByTestId('submitReservationBtn');
  }
}
