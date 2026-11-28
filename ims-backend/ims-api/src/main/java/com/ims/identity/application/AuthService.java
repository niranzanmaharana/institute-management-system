package com.ims.identity.application;

import com.ims.identity.domain.LoginAudit;
import com.ims.identity.domain.Permission;
import com.ims.identity.domain.RefreshToken;
import com.ims.identity.domain.Role;
import com.ims.identity.domain.UserAccount;
import com.ims.identity.infrastructure.LoginAuditRepository;
import com.ims.identity.infrastructure.RefreshTokenRepository;
import com.ims.identity.infrastructure.UserAccountRepository;
import com.ims.identity.security.JwtService;
import com.ims.platform.institute.infrastructure.InstituteJpaRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {

  private static final Logger log = LoggerFactory.getLogger(AuthService.class);

  private final UserAccountRepository userAccountRepository;
  private final InstituteJpaRepository instituteJpaRepository;
  private final RefreshTokenRepository refreshTokenRepository;
  private final LoginAuditRepository loginAuditRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtService jwtService;
  private final UserAvatarService userAvatarService;
  private final long refreshTokenDays;
  private final int maxFailedLogins;
  private final long lockMinutes;

  public AuthService(
      UserAccountRepository userAccountRepository,
      InstituteJpaRepository instituteJpaRepository,
      RefreshTokenRepository refreshTokenRepository,
      LoginAuditRepository loginAuditRepository,
      PasswordEncoder passwordEncoder,
      JwtService jwtService,
      UserAvatarService userAvatarService,
      @Value("${ims.security.refresh-token-days:14}") long refreshTokenDays,
      @Value("${ims.security.max-failed-logins:5}") int maxFailedLogins,
      @Value("${ims.security.lock-minutes:15}") long lockMinutes) {
    this.userAccountRepository = userAccountRepository;
    this.instituteJpaRepository = instituteJpaRepository;
    this.refreshTokenRepository = refreshTokenRepository;
    this.loginAuditRepository = loginAuditRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtService = jwtService;
    this.userAvatarService = userAvatarService;
    this.refreshTokenDays = refreshTokenDays;
    this.maxFailedLogins = Math.max(1, maxFailedLogins);
    this.lockMinutes = Math.max(1, lockMinutes);
  }

  public record AuthTokens(String accessToken, String refreshToken, UserView user) {}

  public record UserView(
      Long id,
      String username,
      String firstName,
      String lastName,
      String email,
      Long instituteId,
      String instituteName,
      String instituteCode,
      String avatarUrl,
      String avatarDownloadUrl,
      Set<String> roles,
      Set<String> permissions) {}

  public record ProfileView(
      Long id,
      String username,
      String firstName,
      String lastName,
      String email,
      String phone,
      String addressLine1,
      String addressLine2,
      String city,
      String state,
      String postalCode,
      String country,
      String avatarUrl,
      String avatarDownloadUrl) {}

  public record UpdateProfileCommand(
      String firstName,
      String lastName,
      String email,
      String phone,
      String addressLine1,
      String addressLine2,
      String city,
      String state,
      String postalCode,
      String country) {}

  @Transactional
  public AuthTokens login(String usernameOrEmail, String password, String ip, String userAgent) {
    String login = usernameOrEmail == null ? "" : usernameOrEmail.trim();
    UserAccount user = resolveUser(login);
    if (user != null && user.isActive() && user.isLocked()) {
      loginAuditRepository.save(new LoginAudit(user.getId(), login, false, ip, userAgent));
      log.warn(
          "Login blocked (locked) userId={} login={} instituteId={} ip={}",
          user.getId(),
          login,
          user.getInstituteId() == null ? "-" : user.getInstituteId(),
          ip == null ? "-" : ip);
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }
    if (user == null || !user.isActive() || !passwordEncoder.matches(password, user.getPasswordHash())) {
      if (user != null && user.isActive()) {
        user.registerFailedLogin(maxFailedLogins, lockMinutes);
        userAccountRepository.save(user);
      }
      loginAuditRepository.save(
          new LoginAudit(user == null ? null : user.getId(), login, false, ip, userAgent));
      log.warn("Login failed login={} ip={}", login, ip == null ? "-" : ip);
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }

    user.markLogin();
    userAccountRepository.save(user);
    loginAuditRepository.save(new LoginAudit(user.getId(), user.getUsername(), true, ip, userAgent));
    log.info(
        "Login success userId={} username={} instituteId={}",
        user.getId(),
        user.getUsername(),
        user.getInstituteId() == null ? "-" : user.getInstituteId());

    return issueTokens(user);
  }

  @Transactional
  public AuthTokens refresh(String refreshTokenRaw) {
    String hash = sha256(refreshTokenRaw);
    RefreshToken stored =
        refreshTokenRepository
            .findByTokenHash(hash)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid refresh token"));
    if (!stored.isUsable()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token expired or revoked");
    }
    UserAccount user =
        userAccountRepository
            .findById(stored.getUserId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
    if (!user.isActive()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User inactive");
    }
    stored.revoke();
    refreshTokenRepository.save(stored);
    return issueTokens(user);
  }

  @Transactional
  public void logout(String refreshTokenRaw) {
    if (refreshTokenRaw == null || refreshTokenRaw.isBlank()) {
      return;
    }
    refreshTokenRepository
        .findByTokenHash(sha256(refreshTokenRaw))
        .ifPresent(
            token -> {
              token.revoke();
              refreshTokenRepository.save(token);
            });
  }

  @Transactional(readOnly = true)
  public UserView me(Long userId) {
    UserAccount user =
        userAccountRepository
            .findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    return toView(user);
  }

  @Transactional
  public void changePassword(Long userId, String currentPassword, String newPassword) {
    if (currentPassword == null || currentPassword.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is required");
    }
    if (newPassword == null || newPassword.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New password is required");
    }
    String trimmedNew = newPassword.trim();
    if (trimmedNew.length() < 8 || trimmedNew.length() > 72) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "New password must be 8–72 characters");
    }
    UserAccount user =
        userAccountRepository
            .findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    if (user.getDeletedAt() != null || !user.isActive()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is not active");
    }
    if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect");
    }
    if (passwordEncoder.matches(trimmedNew, user.getPasswordHash())) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "New password must be different from the current password");
    }
    user.changePassword(passwordEncoder.encode(trimmedNew));
    userAccountRepository.save(user);
    log.info("Password changed userId={}", userId);
  }

  @Transactional(readOnly = true)
  public ProfileView getProfile(Long userId) {
    return toProfile(requireActiveUser(userId));
  }

  @Transactional
  public ProfileView updateProfile(Long userId, UpdateProfileCommand command) {
    UserAccount user = requireActiveUser(userId);
    if (command.email() == null || command.email().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
    }
    String email = command.email().trim().toLowerCase();
    if (email.length() > 255 || !email.contains("@")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid email");
    }
    userAccountRepository
        .findByEmailIgnoreCase(email)
        .filter(other -> !other.getId().equals(user.getId()))
        .ifPresent(
            other -> {
              throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already exists");
            });

    String firstName = blankToNull(command.firstName());
    String lastName = blankToNull(command.lastName());
    if (firstName != null && firstName.length() > 64) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "First name is too long");
    }
    if (lastName != null && lastName.length() > 64) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Last name is too long");
    }
    String phone = blankToNull(command.phone());
    if (phone != null && phone.length() > 32) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phone must be at most 32 characters");
    }
    String line1 = blankToNull(command.addressLine1());
    String line2 = blankToNull(command.addressLine2());
    String city = blankToNull(command.city());
    String state = blankToNull(command.state());
    String postalCode = blankToNull(command.postalCode());
    String country = blankToNull(command.country());
    if (line1 != null && line1.length() > 255) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Address line 1 is too long");
    }
    if (line2 != null && line2.length() > 255) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Address line 2 is too long");
    }
    if (city != null && city.length() > 64) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "City is too long");
    }
    if (state != null && state.length() > 64) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "State is too long");
    }
    if (postalCode != null && postalCode.length() > 16) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Postal code is too long");
    }
    if (country != null && country.length() > 64) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Country is too long");
    }

    user.updateProfile(
        firstName, lastName, email, phone, line1, line2, city, state, postalCode, country);
    userAccountRepository.save(user);
    log.info("Profile updated userId={}", userId);
    return toProfile(user);
  }

  private UserAccount requireActiveUser(Long userId) {
    UserAccount user =
        userAccountRepository
            .findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    if (user.getDeletedAt() != null || !user.isActive()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is not active");
    }
    return user;
  }

  @Transactional
  public ProfileView uploadAvatarComplete(Long userId, String storageKey) {
    UserAccount user = userAvatarService.completeUpload(userId, storageKey);
    log.info("Avatar updated userId={}", userId);
    return toProfile(user);
  }

  public com.ims.platform.institute.api.InstituteLogoUploadResponse initAvatarUpload(
      Long userId, String fileName, String contentType, long fileSize) {
    return userAvatarService.initUpload(userId, fileName, contentType, fileSize);
  }

  private ProfileView toProfile(UserAccount user) {
    return new ProfileView(
        user.getId(),
        user.getUsername(),
        user.getFirstName(),
        user.getLastName(),
        user.getEmail(),
        user.getPhone(),
        user.getAddressLine1(),
        user.getAddressLine2(),
        user.getCity(),
        user.getState(),
        user.getPostalCode(),
        user.getCountry(),
        user.getAvatarUrl(),
        userAvatarService.resolveDisplayUrl(user.getAvatarUrl()));
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private AuthTokens issueTokens(UserAccount user) {
    Set<String> roles = user.getRoles().stream().map(Role::getCode).collect(Collectors.toSet());
    Set<String> permissions =
        user.getRoles().stream()
            .flatMap(role -> role.getPermissions().stream())
            .map(Permission::getCode)
            .collect(Collectors.toSet());

    String access =
        jwtService.createAccessToken(
            user.getId(), user.getUsername(), user.getInstituteId(), roles, permissions);
    String refreshRaw = UUID.randomUUID() + "." + UUID.randomUUID();
    Instant expiresAt = Instant.now().plusSeconds(refreshTokenDays * 24 * 3600);
    refreshTokenRepository.save(new RefreshToken(user.getId(), sha256(refreshRaw), expiresAt));
    return new AuthTokens(access, refreshRaw, toView(user));
  }

  private UserAccount resolveUser(String usernameOrEmail) {
    if (usernameOrEmail == null || usernameOrEmail.isBlank()) {
      return null;
    }
    return userAccountRepository
        .findByUsernameAndDeletedAtIsNull(usernameOrEmail)
        .or(() -> userAccountRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(usernameOrEmail))
        .orElse(null);
  }

  private UserView toView(UserAccount user) {
    Set<String> roles = user.getRoles().stream().map(Role::getCode).collect(Collectors.toSet());
    Set<String> permissions =
        user.getRoles().stream()
            .flatMap(role -> role.getPermissions().stream())
            .map(Permission::getCode)
            .collect(Collectors.toSet());
    String instituteName = null;
    String instituteCode = null;
    if (user.getInstituteId() != null) {
      var institute = instituteJpaRepository.findById(user.getInstituteId()).orElse(null);
      if (institute != null) {
        instituteName = institute.getName();
        instituteCode = institute.getCode();
      }
    }
    return new UserView(
        user.getId(),
        user.getUsername(),
        user.getFirstName(),
        user.getLastName(),
        user.getEmail(),
        user.getInstituteId(),
        instituteName,
        instituteCode,
        user.getAvatarUrl(),
        userAvatarService.resolveDisplayUrl(user.getAvatarUrl()),
        roles,
        permissions);
  }

  private static String sha256(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
