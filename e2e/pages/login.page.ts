import { Page, expect } from '@playwright/test';

import { RoleCredentials } from '../fixtures/test-data';

export class LoginPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/login');
    await expect(this.page.getByLabel('Usuario')).toBeVisible();
  }

  async login(creds: RoleCredentials): Promise<void> {
    await this.goto();
    await this.page.getByLabel('Usuario').fill(creds.username);
    await this.page.getByLabel('Contraseña').fill(creds.password);
    await this.page.getByRole('button', { name: 'Iniciar sesión' }).click();
    await expect(this.page.locator('#home-logged-message')).toBeVisible();
  }

  async logout(): Promise<void> {
    await this.page.locator('[data-cy="accountMenu"]').click();
    await this.page.locator('[data-cy="logout"]').click();
    await expect(this.page.getByRole('link', { name: /Crea una cuenta/i })).toBeVisible();
  }
}
