import { Locator, Page, expect } from '@playwright/test';

export class AdminSpacesPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/admin/spaces');
    await expect(this.page.getByRole('heading', { name: 'Gestión de espacios' })).toBeVisible();
  }

  async createSpace(input: {
    code: string;
    name: string;
    typeLabel: 'Aula' | 'Laboratorio' | 'Sala de estudio' | 'Auditorio';
    capacity: number;
    location: string;
    professorOnly?: boolean;
  }): Promise<void> {
    await this.page.getByLabel('Código único').fill(input.code);
    await this.page.getByLabel('Nombre').fill(input.name);
    await this.page.getByLabel('Tipo').selectOption({ label: input.typeLabel });
    await this.page.getByLabel('Capacidad').fill(String(input.capacity));
    await this.page.getByLabel('Ubicación').fill(input.location);
    if (input.professorOnly) {
      await this.page.getByLabel('Restringido a docentes y administradores').check();
    }
    await this.page.getByRole('button', { name: 'Crear espacio' }).click();
    await expect(this.page.locator('[data-cy="adminSpacesSuccessAlert"]')).toBeVisible();
  }

  spaceRow(code: string): Locator {
    return this.page.locator(`[data-cy="adminSpaceRow-${code}"]`);
  }

  saveButton(): Locator {
    return this.page.locator('[data-cy="saveSpaceBtn"]');
  }
}
