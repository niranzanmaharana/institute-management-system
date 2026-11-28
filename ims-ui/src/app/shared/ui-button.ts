import { Component, Input } from '@angular/core';

@Component({
  selector: 'app-ui-button',
  template: `
    <button
      class="btn"
      [type]="type"
      [disabled]="disabled || loading"
      [class.btn--block]="block"
      [class.btn--icon-only]="iconOnly"
    >
      @if (loading) {
        <i class="fa-solid fa-spinner fa-spin btn__icon" aria-hidden="true"></i>
        <span class="btn__label">Please wait…</span>
      } @else {
        @if (icon) {
          <i [attr.class]="'fa-solid btn__icon ' + iconClass" aria-hidden="true"></i>
        }
        @if (!iconOnly) {
          <span class="btn__label"><ng-content /></span>
        }
      }
    </button>
  `,
  styles: `
    .btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 0.45rem;
      border: 0;
      border-radius: 10px;
      background: linear-gradient(145deg, var(--ims-primary), color-mix(in srgb, var(--ims-primary) 78%, #15233a));
      color: #fff;
      font: inherit;
      font-weight: 700;
      padding: 0.75rem 1rem;
      cursor: pointer;
      min-height: 44px;
      line-height: 1.2;
      box-shadow: 0 1px 2px color-mix(in srgb, var(--ims-primary) 22%, transparent);
      transition: filter 0.15s ease, transform 0.15s ease;
    }
    .btn:hover:not(:disabled) {
      filter: brightness(1.04);
    }
    .btn__icon {
      flex-shrink: 0;
      font-size: 0.95em;
      line-height: 1;
    }
    .btn__label {
      min-width: 0;
    }
    .btn--icon-only {
      width: 44px;
      padding-left: 0;
      padding-right: 0;
    }
    .btn:disabled {
      opacity: 0.65;
      cursor: not-allowed;
    }
    .btn--block {
      width: 100%;
    }
    .btn:focus-visible {
      outline: 2px solid var(--ims-primary-light);
      outline-offset: 2px;
    }
  `,
})
export class UiButton {
  /** Font Awesome icon name without the `fa-solid` prefix, e.g. `fa-plus`. */
  @Input() icon = '';
  @Input() iconOnly = false;
  @Input() type: 'button' | 'submit' = 'button';
  @Input() loading = false;
  @Input() disabled = false;
  @Input() block = false;

  get iconClass(): string {
    const name = (this.icon || '').trim();
    if (!name) {
      return '';
    }
    return name.startsWith('fa-') ? name : `fa-${name}`;
  }
}
