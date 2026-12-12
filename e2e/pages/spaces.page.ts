import { Locator, Page, expect } from '@playwright/test';

export class SpacesPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/spaces');
    await expect(this.page.getByRole('heading', { name: 'Espacios universitarios' })).toBeVisible();
  }

  async filterBySearch(query: string): Promise<void> {
    await this.page.getByLabel('Buscar por nombre o código').fill(query);
    await this.page.getByRole('button', { name: 'Filtrar' }).click();
  }

  spaceCard(code: string): Locator {
    return this.page.locator(`[data-cy="spaceCard-${code}"]`);
  }

  async openSpacePanel(code: string): Promise<void> {
    const card = this.spaceCard(code);
    await expect(card).toBeVisible();
    await card.getByRole('button').click();
    await expect(this.page.locator('[data-cy="reservationPanel"]')).toBeVisible();
  }

  async submitReservation(input: { date: string; startHour: number; endHour: number; purpose: string }): Promise<void> {
    const dateInput = this.page.getByLabel('Fecha');
    await dateInput.fill(input.date);
    await dateInput.dispatchEvent('change');

    const startLabel = `${String(input.startHour).padStart(2, '0')}:00`;
    const endLabel = `${String(input.endHour).padStart(2, '0')}:00`;
    await this.page.getByLabel('Hora inicio').selectOption({ label: startLabel });
    await this.page.getByLabel('Hora fin').selectOption({ label: endLabel });
    await this.page.getByLabel('Motivo de la reserva').fill(input.purpose);
    await this.page.getByRole('button', { name: 'Solicitar reserva' }).click();
  }

  successAlert(): Locator {
    return this.page.locator('[data-cy="reservationSuccessAlert"]');
  }

  lastUpdatedIndicator(): Locator {
    return this.page.locator('[data-cy="catalogLastUpdated"]');
  }

  offlineCatalogNotice(): Locator {
    return this.page.locator('[data-cy="offlineCatalogNotice"]');
  }

  offlineAvailabilityWarning(): Locator {
    return this.page.locator('[data-cy="offlineAvailabilityWarning"]');
  }

  liveAvailabilitySlots(): Locator {
    return this.page.locator('[data-cy="availabilitySlots"]');
  }

  submitReservationButton(): Locator {
    return this.page.locator('[data-cy="submitReservationBtn"]');
  }
}
