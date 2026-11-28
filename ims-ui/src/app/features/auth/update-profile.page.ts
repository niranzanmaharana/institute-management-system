import { Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { httpErrorMessage } from '../../core/http-error';
import { ToastService } from '../../shared/toast.service';
import { UiButton } from '../../shared/ui-button';
import { UiCard } from '../../shared/ui-card';
import { UiInput } from '../../shared/ui-input';

@Component({
  selector: 'app-update-profile-page',
  imports: [ReactiveFormsModule, RouterLink, UiButton, UiCard, UiInput],
  templateUrl: './update-profile.page.html',
  styleUrl: './update-profile.page.scss',
})
export class UpdateProfilePage implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly toasts = inject(ToastService);

  readonly loading = signal(true);
  readonly submitting = signal(false);

  get homePath(): string {
    return this.auth.homePath();
  }

  readonly form = this.fb.nonNullable.group({
    username: [{ value: '', disabled: true }],
    firstName: ['', Validators.maxLength(64)],
    lastName: ['', Validators.maxLength(64)],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(255)]],
    phone: ['', Validators.maxLength(32)],
    addressLine1: ['', Validators.maxLength(255)],
    addressLine2: ['', Validators.maxLength(255)],
    city: ['', Validators.maxLength(64)],
    state: ['', Validators.maxLength(64)],
    postalCode: ['', Validators.maxLength(16)],
    country: ['', Validators.maxLength(64)],
  });

  ngOnInit(): void {
    this.auth.getProfile().subscribe({
      next: (profile) => {
        this.form.patchValue({
          username: profile.username ?? '',
          firstName: profile.firstName ?? '',
          lastName: profile.lastName ?? '',
          email: profile.email ?? '',
          phone: profile.phone ?? '',
          addressLine1: profile.addressLine1 ?? '',
          addressLine2: profile.addressLine2 ?? '',
          city: profile.city ?? '',
          state: profile.state ?? '',
          postalCode: profile.postalCode ?? '',
          country: profile.country ?? '',
        });
        this.loading.set(false);
      },
      error: (err) => {
        this.loading.set(false);
        this.toasts.danger(httpErrorMessage(err, 'Could not load profile.'));
      },
    });
  }

  submit(): void {
    if (this.form.invalid || this.submitting() || this.loading()) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.submitting.set(true);
    this.auth
      .updateProfile({
        firstName: value.firstName.trim() || null,
        lastName: value.lastName.trim() || null,
        email: value.email.trim(),
        phone: value.phone.trim() || null,
        addressLine1: value.addressLine1.trim() || null,
        addressLine2: value.addressLine2.trim() || null,
        city: value.city.trim() || null,
        state: value.state.trim() || null,
        postalCode: value.postalCode.trim() || null,
        country: value.country.trim() || null,
      })
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.toasts.success('Profile updated.');
        },
        error: (err) => {
          this.submitting.set(false);
          this.toasts.danger(httpErrorMessage(err, 'Could not update profile.'));
        },
      });
  }
}
