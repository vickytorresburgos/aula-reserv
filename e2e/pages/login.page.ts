import { Locator, Page, expect } from '@playwright/test';

import { RoleCredentials } from '../fixtures/test-data';

export class LoginPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/login');
    await expect(this.page.getByTestId('username')).toBeVisible();
  }

  async fillCredentialsAndSubmit(username: string, password: string): Promise<void> {
    await this.page.getByTestId('username').fill(username);
    await this.page.getByTestId('password').fill(password);
    await this.page.getByTestId('submit').click();
  }

  async login(creds: RoleCredentials): Promise<void> {
    await this.goto();
    await this.fillCredentialsAndSubmit(creds.username, creds.password);
    await expect(this.page.getByTestId('homeLoggedMessage')).toBeVisible();
  }

  async logout(): Promise<void> {
    await this.page.getByTestId('accountMenu').click();
    await this.page.getByTestId('logout').click();
    await expect(this.page.getByTestId('homeRegisterLink')).toBeVisible();
  }

  loginErrorAlert(): Locator {
    return this.page.getByTestId('loginError');
  }
}
