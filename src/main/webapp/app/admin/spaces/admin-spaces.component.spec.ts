import { ComponentFixture, TestBed, waitForAsync } from '@angular/core/testing';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { of, throwError } from 'rxjs';
import { TranslateModule } from '@ngx-translate/core';
import { FaIconLibrary } from '@fortawesome/angular-fontawesome';

import { fontAwesomeIcons } from 'app/config/font-awesome-icons';
import { ISpace } from 'app/features/spaces/space.model';
import { SpaceService } from 'app/features/spaces/space.service';
import AdminSpacesComponent from './admin-spaces.component';

describe('AdminSpacesComponent', () => {
  let comp: AdminSpacesComponent;
  let fixture: ComponentFixture<AdminSpacesComponent>;
  let spaceService: SpaceService;

  const sampleSpace: ISpace = {
    id: 1,
    code: 'AULA-101',
    name: 'Aula 101',
    type: 'CLASSROOM',
    location: 'Edificio Central',
    capacity: 40,
    status: 'AVAILABLE',
    professorOnly: false,
    requiresApproval: true,
  };

  beforeEach(waitForAsync(() => {
    TestBed.configureTestingModule({
      imports: [AdminSpacesComponent, TranslateModule.forRoot()],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  }));

  beforeEach(() => {
    TestBed.inject(FaIconLibrary).addIcons(...fontAwesomeIcons);
    fixture = TestBed.createComponent(AdminSpacesComponent);
    comp = fixture.componentInstance;
    spaceService = TestBed.inject(SpaceService);
    jest.spyOn(spaceService, 'query').mockReturnValue(of(new HttpResponse({ body: [sampleSpace] })));
  });

  it('should validate capacity >= 1 and create space normalizing code to uppercase', () => {
    // Arrange
    fixture.detectChanges();
    comp.spaceForm.patchValue({ code: 'lab-01', name: 'Lab 1', type: 'LABORATORY', location: 'Piso 2', capacity: 0 });
    expect(comp.spaceForm.invalid).toBe(true);

    jest.spyOn(spaceService, 'create').mockReturnValue(of({ ...sampleSpace, id: 2, code: 'LAB-01' }));

    // Act
    comp.spaceForm.patchValue({ capacity: 25 });
    comp.saveSpace();

    // Assert
    expect(spaceService.create).toHaveBeenCalledWith(expect.objectContaining({ code: 'LAB-01', capacity: 25 }));
    expect(comp.successMessage()).toContain('LAB-01');
  });

  it('should edit an existing space and surface 409 conflict on duplicate code', () => {
    // Arrange
    fixture.detectChanges();
    const updateSpy = jest
      .spyOn(spaceService, 'update')
      .mockReturnValueOnce(of({ ...sampleSpace, capacity: 60 }))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'space.code.exists' } })));

    // Act: successful edit
    comp.startEdit(sampleSpace);
    comp.spaceForm.patchValue({ capacity: 60 });
    comp.saveSpace();

    // Assert
    expect(updateSpy).toHaveBeenCalledWith(1, expect.objectContaining({ code: 'AULA-101', capacity: 60 }));
    expect(comp.successMessage()).toContain('actualizado');

    // Act: duplicate code error
    comp.startEdit(sampleSpace);
    comp.saveSpace();
    expect(comp.errorMessage()).toContain('Ya existe un espacio');
  });

  it('should display conflict error when status transition or physical delete is blocked by reservations', () => {
    // Arrange
    fixture.detectChanges();
    jest
      .spyOn(spaceService, 'updateStatus')
      .mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'space.has.active.future.reservations' } })),
      );
    jest
      .spyOn(spaceService, 'delete')
      .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'space.has.reservations' } })));

    // Act & Assert: blocked status change (RN-05)
    comp.changeStatus(sampleSpace, 'MAINTENANCE');
    fixture.detectChanges();
    expect(comp.errorMessage()).toContain('reservas futuras activas');

    // Act & Assert: blocked physical deletion (RN-04)
    comp.confirmDelete(sampleSpace);
    fixture.detectChanges();
    expect(comp.errorMessage()).toContain('historial de reservas');
  });
});
