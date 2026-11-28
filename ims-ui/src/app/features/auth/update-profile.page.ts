import { Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { httpErrorMessage } from '../../core/http-error';
import { ToastService } from '../../shared/toast.service';
import { UiButton } from '../../shared/ui-button';
import { UiCard } from '../../shared/ui-card';
import { UiInput } from '../../shared/ui-input';
import { InstituteLogoComponent } from '../institutes/institute-logo.component';

@Component({
  selector: 'app-update-profile-page',
  imports: [ReactiveFormsModule, RouterLink, UiButton, UiCard, UiInput, InstituteLogoComponent],
  templateUrl: './update-profile.page.html',
  styleUrl: './update-profile.page.scss',
})
export class UpdateProfilePage implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly toasts = inject(ToastService);

  readonly loading = signal(true);
  readonly submitting = signal(false);
  readonly avatarUploading = signal(false);
  readonly avatarPreviewUrl = signal<string | null>(null);
  readonly displayName = signal('');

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
        this.avatarPreviewUrl.set(profile.avatarDownloadUrl || null);
        this.refreshDisplayName(profile.firstName, profile.lastName, profile.username);
        this.loading.set(false);
      },
      error: (err) => {
        this.loading.set(false);
        this.toasts.danger(httpErrorMessage(err, 'Could not load profile.'));
      },
    });
  }

  async onAvatarSelected(file: File): Promise<void> {
    if (this.avatarUploading()) {
      return;
    }
    this.avatarUploading.set(true);
    try {
      const profile = await this.auth.uploadAvatar(file);
      this.avatarPreviewUrl.set(profile.avatarDownloadUrl || null);
      this.toasts.success('Profile photo updated.');
    } catch (err) {
      this.toasts.danger(avatarUploadError(err));
    } finally {
      this.avatarUploading.set(false);
    }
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
          this.refreshDisplayName(value.firstName, value.lastName, value.username);
          this.toasts.success('Profile updated.');
        },
        error: (err) => {
          this.submitting.set(false);
          this.toasts.danger(httpErrorMessage(err, 'Could not update profile.'));
        },
      });
  }

  private refreshDisplayName(
    firstName: string | null | undefined,
    lastName: string | null | undefined,
    username: string | null | undefined,
  ): void {
    const first = (firstName ?? '').trim();
    const last = (lastName ?? '').trim();
    if (first && last) {
      this.displayName.set(`${first} ${last}`);
      return;
    }
    if (first) {
      this.displayName.set(first);
      return;
    }
    this.displayName.set((username ?? '').trim() || 'User');
  }
}

function avatarUploadError(err: unknown): string {
  if (err instanceof Error && err.message) {
    return err.message;
  }
  return httpErrorMessage(err, 'Could not upload profile photo.');
}
