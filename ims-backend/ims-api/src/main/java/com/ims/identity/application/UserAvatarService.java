package com.ims.identity.application;

import com.ims.identity.domain.UserAccount;
import com.ims.identity.infrastructure.UserAccountRepository;
import com.ims.platform.institute.api.InstituteLogoUploadResponse;
import com.ims.platform.storage.ObjectStorage;
import com.ims.platform.storage.StorageProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UserAvatarService {

  private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png");
  private static final long MAX_BYTES = 5L * 1024 * 1024;

  private final UserAccountRepository userAccountRepository;
  private final ObjectStorage objectStorage;
  private final StorageProperties storageProperties;

  public UserAvatarService(
      UserAccountRepository userAccountRepository,
      ObjectStorage objectStorage,
      StorageProperties storageProperties) {
    this.userAccountRepository = userAccountRepository;
    this.objectStorage = objectStorage;
    this.storageProperties = storageProperties;
  }

  @Transactional
  public InstituteLogoUploadResponse initUpload(
      Long userId, String fileName, String contentType, long fileSize) {
    UserAccount user = requireActiveUser(userId);
    String normalizedType = normalizeImageType(contentType);
    validateSize(fileSize);
    String safeName = sanitizeFileName(fileName);
    validateExtension(safeName, normalizedType);

    String storageKey = avatarKeyPrefix(user) + UUID.randomUUID() + "-" + safeName;
    Duration expiry = Duration.ofMinutes(Math.max(1, storageProperties.presignExpiryMinutes()));
    String uploadUrl = objectStorage.presignPut(storageKey, normalizedType, fileSize, expiry);
    return new InstituteLogoUploadResponse(
        storageKey, uploadUrl, Instant.now().plus(expiry), Map.of("Content-Type", normalizedType));
  }

  @Transactional
  public UserAccount completeUpload(Long userId, String storageKey) {
    UserAccount user = requireActiveUser(userId);
    if (storageKey == null || storageKey.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Storage key is required");
    }
    String expectedPrefix = avatarKeyPrefix(user);
    if (!storageKey.startsWith(expectedPrefix)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid storage key");
    }
    if (objectStorage.head(storageKey).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar object not found in storage");
    }
    user.updateAvatarUrl(storageKey);
    return userAccountRepository.save(user);
  }

  public String resolveDisplayUrl(String avatarUrl) {
    if (avatarUrl == null || avatarUrl.isBlank()) {
      return null;
    }
    String trimmed = avatarUrl.trim();
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
      return trimmed;
    }
    Duration expiry = Duration.ofMinutes(Math.max(1, storageProperties.presignExpiryMinutes()));
    String contentType = contentTypeFromKey(trimmed);
    String fileName = trimmed.substring(trimmed.lastIndexOf('/') + 1);
    return objectStorage.presignGet(trimmed, fileName, contentType, expiry, false);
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

  private static String avatarKeyPrefix(UserAccount user) {
    if (user.getInstituteId() != null) {
      return "institutes/" + user.getInstituteId() + "/users/" + user.getId() + "/avatar/";
    }
    return "platform/users/" + user.getId() + "/avatar/";
  }

  private static String normalizeImageType(String contentType) {
    if (contentType == null || contentType.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Content type is required");
    }
    String normalized = contentType.trim().toLowerCase(Locale.ROOT);
    int semicolon = normalized.indexOf(';');
    if (semicolon >= 0) {
      normalized = normalized.substring(0, semicolon).trim();
    }
    if ("image/jpg".equals(normalized)) {
      normalized = "image/jpeg";
    }
    if (!IMAGE_TYPES.contains(normalized)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar must be JPEG or PNG");
    }
    return normalized;
  }

  private static void validateSize(long fileSize) {
    if (fileSize <= 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File size must be greater than 0");
    }
    if (fileSize > MAX_BYTES) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar exceeds the maximum size of 5 MB");
    }
  }

  private static String sanitizeFileName(String fileName) {
    if (fileName == null || fileName.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File name is required");
    }
    String base = fileName.replace('\\', '/');
    int slash = base.lastIndexOf('/');
    if (slash >= 0) {
      base = base.substring(slash + 1);
    }
    String cleaned = base.replaceAll("[^A-Za-z0-9._-]", "_");
    if (cleaned.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File name is invalid");
    }
    if (cleaned.length() > 120) {
      cleaned = cleaned.substring(cleaned.length() - 120);
    }
    return cleaned;
  }

  private static void validateExtension(String fileName, String contentType) {
    String lower = fileName.toLowerCase(Locale.ROOT);
    boolean jpeg = lower.endsWith(".jpg") || lower.endsWith(".jpeg");
    boolean png = lower.endsWith(".png");
    if ("image/jpeg".equals(contentType) && !jpeg) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "JPEG avatar must use .jpg or .jpeg");
    }
    if ("image/png".equals(contentType) && !png) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PNG avatar must use .png");
    }
  }

  private static String contentTypeFromKey(String storageKey) {
    String lower = storageKey.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".png")) {
      return "image/png";
    }
    return "image/jpeg";
  }
}
