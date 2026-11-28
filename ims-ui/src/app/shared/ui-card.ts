import { Component, Input } from '@angular/core';

@Component({
  selector: 'app-ui-card',
  template: `
    <section class="card" [class.card--flush]="flush">
      @if (title) {
        <header class="card__header">
          <h2>{{ title }}</h2>
          <ng-content select="[cardActions]" />
        </header>
      }
      <div class="card__body">
        <ng-content />
      </div>
    </section>
  `,
  styles: `
    .card {
      background: color-mix(in srgb, var(--ims-card-bg) 94%, #fff);
      border-radius: var(--ims-radius);
      box-shadow: var(--ims-shadow);
      border: 1px solid var(--ims-border);
    }
    .card__header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 1rem 1.25rem 0;
    }
    .card__header h2 {
      margin: 0;
      font-size: 1.1rem;
      font-weight: 650;
      font-family: var(--ims-font-display);
      color: var(--ims-text);
    }
    .card__body {
      padding: 1.25rem;
    }
    .card--flush .card__body {
      padding: 0;
    }
  `,
})
export class UiCard {
  @Input() title = '';
  @Input() flush = false;
}
