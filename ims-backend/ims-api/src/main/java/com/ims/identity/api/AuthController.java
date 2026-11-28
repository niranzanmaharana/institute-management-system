package com.ims.identity.api;

import com.ims.identity.application.AuthService;
import com.ims.identity.application.AuthService.AuthTokens;
import com.ims.identity.application.AuthService.ProfileView;
import com.ims.identity.application.AuthService.UpdateProfileCommand;
import com.ims.identity.application.AuthService.UserView;
import com.ims.identity.security.ImsUserPrincipal;
import com.ims.platform.institute.api.InstituteLogoUploadResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth", description = "Authentication and current user")
public class AuthController {

  private final AuthService authService;

  public AuthController(AuthService authService) {
    this.authService = authService;
  }

  public record LoginRequest(
      @NotBlank String username,
      @NotBlank String password) {}

  public record RefreshRequest(@NotBlank String refreshToken) {}

  public record LogoutRequest(String refreshToken) {}

  public record ChangePasswordRequest(
      @NotBlank String currentPassword,
      @NotBlank @Size(min = 8, max = 72) String newPassword) {}

  public record UpdateProfileRequest(
      @Size(max = 64) String firstName,
      @Size(max = 64) String lastName,
      @NotBlank @Email @Size(max = 255) String email,
      @Size(max = 32) String phone,
      @Size(max = 255) String addressLine1,
      @Size(max = 255) String addressLine2,
      @Size(max = 64) String city,
      @Size(max = 64) String state,
      @Size(max = 16) String postalCode,
      @Size(max = 64) String country) {}

  public record InitAvatarUploadRequest(
      @NotBlank @Size(max = 255) String fileName,
      @NotBlank @Size(max = 128) String contentType,
      @Positive long fileSize) {}

  public record CompleteAvatarUploadRequest(@NotBlank String storageKey) {}

  @PostMapping("/login")
  @Operation(summary = "Login with username or email; institute is resolved from the account")
  public AuthTokens login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
    return authService.login(
        request.username(),
        request.password(),
        http.getRemoteAddr(),
        http.getHeader("User-Agent"));
  }

  @PostMapping("/refresh")
  @Operation(summary = "Refresh access token")
  public AuthTokens refresh(@Valid @RequestBody RefreshRequest request) {
    return authService.refresh(request.refreshToken());
  }

  @PostMapping("/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Revoke refresh token")
  @SecurityRequirement(name = "bearer-jwt")
  public void logout(@RequestBody(required = false) LogoutRequest request) {
    authService.logout(request == null ? null : request.refreshToken());
  }

  @GetMapping("/me")
  @Operation(summary = "Current user")
  @SecurityRequirement(name = "bearer-jwt")
  public UserView me(@AuthenticationPrincipal ImsUserPrincipal principal) {
    return authService.me(principal.getUserId());
  }

  @PostMapping("/change-password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Change password for the signed-in user")
  @SecurityRequirement(name = "bearer-jwt")
  public void changePassword(
      @AuthenticationPrincipal ImsUserPrincipal principal,
      @Valid @RequestBody ChangePasswordRequest request) {
    authService.changePassword(
        principal.getUserId(), request.currentPassword(), request.newPassword());
  }

  @GetMapping("/profile")
  @Operation(summary = "Get editable profile for the signed-in user")
  @SecurityRequirement(name = "bearer-jwt")
  public ProfileView getProfile(@AuthenticationPrincipal ImsUserPrincipal principal) {
    return authService.getProfile(principal.getUserId());
  }

  @PutMapping("/profile")
  @Operation(
      summary =
          "Update limited profile fields (name, email, phone, address). Username cannot be changed.")
  @SecurityRequirement(name = "bearer-jwt")
  public ProfileView updateProfile(
      @AuthenticationPrincipal ImsUserPrincipal principal,
      @Valid @RequestBody UpdateProfileRequest request) {
    return authService.updateProfile(
        principal.getUserId(),
        new UpdateProfileCommand(
            request.firstName(),
            request.lastName(),
            request.email(),
            request.phone(),
            request.addressLine1(),
            request.addressLine2(),
            request.city(),
            request.state(),
            request.postalCode(),
            request.country()));
  }

  @PostMapping("/profile/avatar/uploads")
  @Operation(summary = "Init profile avatar upload (presigned PUT)")
  @SecurityRequirement(name = "bearer-jwt")
  public InstituteLogoUploadResponse initAvatarUpload(
      @AuthenticationPrincipal ImsUserPrincipal principal,
      @Valid @RequestBody InitAvatarUploadRequest request) {
    return authService.initAvatarUpload(
        principal.getUserId(), request.fileName(), request.contentType(), request.fileSize());
  }

  @PostMapping("/profile/avatar/complete")
  @Operation(summary = "Complete profile avatar upload")
  @SecurityRequirement(name = "bearer-jwt")
  public ProfileView completeAvatarUpload(
      @AuthenticationPrincipal ImsUserPrincipal principal,
      @Valid @RequestBody CompleteAvatarUploadRequest request) {
    return authService.uploadAvatarComplete(principal.getUserId(), request.storageKey());
  }
}
