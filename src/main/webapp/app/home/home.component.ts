import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { Router, RouterModule } from '@angular/router';
import { Subject } from 'rxjs';
import { takeUntil } from 'rxjs/operators';

import SharedModule from 'app/shared/shared.module';
import HasAnyAuthorityDirective from 'app/shared/auth/has-any-authority.directive';
import { AccountService } from 'app/core/auth/account.service';
import { Account } from 'app/core/auth/account.model';
import { NetworkStatusService } from 'app/core/pwa/network-status.service';
import { SpaceOfflineCatalogService } from 'app/core/pwa/space-offline-catalog.service';
import { INSTITUTIONAL_TIMEZONE, formatUtcInstantToZone } from 'app/shared/date/utc-datetime.util';

@Component({
  selector: 'jhi-home',
  templateUrl: './home.component.html',
  styleUrl: './home.component.scss',
  imports: [SharedModule, RouterModule, HasAnyAuthorityDirective],
})
export default class HomeComponent implements OnInit, OnDestroy {
  account = signal<Account | null>(null);
  isOffline = inject(NetworkStatusService).isOffline;
  hasOfflineCatalog = inject(SpaceOfflineCatalogService).hasCatalog;
  offlineCatalogUpdatedAt = computed(() => {
    const updatedAt = this.spaceOfflineCatalogService.lastUpdatedAt();
    return updatedAt ? formatUtcInstantToZone(updatedAt, INSTITUTIONAL_TIMEZONE, 'DD/MM/YYYY HH:mm') : null;
  });

  private readonly destroy$ = new Subject<void>();

  private readonly accountService = inject(AccountService);
  private readonly router = inject(Router);
  private readonly spaceOfflineCatalogService = inject(SpaceOfflineCatalogService);

  ngOnInit(): void {
    this.accountService
      .getAuthenticationState()
      .pipe(takeUntil(this.destroy$))
      .subscribe(account => this.account.set(account));
  }

  login(): void {
    this.router.navigate(['/login']);
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }
}
