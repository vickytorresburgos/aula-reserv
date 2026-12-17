import { Locator, Page, expect } from '@playwright/test';

export class AdminSpacesPage {
  constructor(private readonly page: Page) {}

  async goto(): Promise<void> {
    await this.page.goto('/admin/spaces');
    await expect(this.page.getByTestId('adminSpacesHeading')).toBeVisible();
  }

  async createSpace(input: {
    code: string;
    name: string;
    type: 'CLASSROOM' | 'LABORATORY' | 'STUDY_ROOM' | 'AUDITORIUM';
    capacity: number;
    location: string;
    professorOnly?: boolean;
  }): Promise<void> {
    await this.page.getByTestId('spaceCodeInput').fill(input.code);
    await this.page.getByTestId('spaceNameInput').fill(input.name);
    await this.page.getByTestId('spaceTypeInput').selectOption(input.type);
    await this.page.getByTestId('spaceCapacityInput').fill(String(input.capacity));
    await this.page.getByTestId('spaceLocationInput').fill(input.location);
    if (input.professorOnly) {
      await this.page.getByTestId('spaceTeacherOnlyInput').check();
    }
    await this.page.getByTestId('saveSpaceBtn').click();
    await expect(this.page.getByTestId('adminSpacesSuccessAlert')).toBeVisible();
  }

  spaceRow(code: string): Locator {
    return this.page.getByTestId(`adminSpaceRow-${code}`);
  }

  saveButton(): Locator {
    return this.page.getByTestId('saveSpaceBtn');
  }

  editButton(code: string): Locator {
    return this.page.getByTestId(`editSpaceBtn-${code}`);
  }

  setMaintenanceButton(code: string): Locator {
    return this.page.getByTestId(`setMaintenanceBtn-${code}`);
  }

  deleteButton(code: string): Locator {
    return this.page.getByTestId(`deleteSpaceBtn-${code}`);
  }
}
