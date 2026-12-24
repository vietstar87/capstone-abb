import { DOCUMENT } from '@angular/common';
import { Injectable, inject } from '@angular/core';

/** Polite/assertive live-region announcements for screen readers (status changes, errors). */
@Injectable({ providedIn: 'root' })
export class Announcer {
  private readonly doc = inject(DOCUMENT);
  private region?: HTMLElement;

  announce(message: string, politeness: 'polite' | 'assertive' = 'polite'): void {
    if (!this.region) {
      this.region = this.doc.createElement('div');
      this.region.setAttribute('data-testid', 'live-region');
      this.region.setAttribute('role', 'status');
      this.region.className = 'sr-only';
      this.doc.body.appendChild(this.region);
    }
    this.region.setAttribute('aria-live', politeness);
    this.region.textContent = '';
    // Re-set on next tick so identical consecutive messages are re-announced.
    setTimeout(() => (this.region!.textContent = message), 50);
  }
}
