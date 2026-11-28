package com.ims.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "users")
public class UserAccount {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "institute_id")
  private Long instituteId;

  @Column(nullable = false, length = 64)
  private String username;

  @Column(name = "first_name", length = 64)
  private String firstName;

  @Column(name = "last_name", length = 64)
  private String lastName;

  @Column(nullable = false)
  private String email;

  @Column(length = 32)
  private String phone;

  @Column(name = "address_line1")
  private String addressLine1;

  @Column(name = "address_line2")
  private String addressLine2;

  @Column(length = 64)
  private String city;

  @Column(length = 64)
  private String state;

  @Column(name = "postal_code", length = 16)
  private String postalCode;

  @Column(length = 64)
  private String country;

  @Column(name = "avatar_url", length = 1024)
  private String avatarUrl;

  @Column(name = "password_hash", nullable = false)
  private String passwordHash;

  @Column(nullable = false, length = 32)
  private String status = "ACTIVE";

  @Column(name = "person_type", nullable = false, length = 32)
  private String personType = "NONE";

  @Column(name = "person_id")
  private Long personId;

  @Column(name = "last_login_at")
  private Instant lastLoginAt;

  @Column(name = "failed_login_count", nullable = false)
  private int failedLoginCount = 0;

  @Column(name = "locked_until")
  private Instant lockedUntil;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @ManyToMany(fetch = FetchType.EAGER)
  @JoinTable(
      name = "user_roles",
      joinColumns = @JoinColumn(name = "user_id"),
      inverseJoinColumns = @JoinColumn(name = "role_id"))
  private Set<Role> roles = new HashSet<>();

  protected UserAccount() {}

  public UserAccount(
      Long instituteId, String username, String email, String passwordHash, Set<Role> roles) {
    this.instituteId = instituteId;
    this.username = username;
    this.email = email;
    this.passwordHash = passwordHash;
    this.roles = roles;
  }

  public Long getId() {
    return id;
  }

  public Long getInstituteId() {
    return instituteId;
  }

  public String getUsername() {
    return username;
  }

  public String getFirstName() {
    return firstName;
  }

  public String getLastName() {
    return lastName;
  }

  public String getEmail() {
    return email;
  }

  public String getPhone() {
    return phone;
  }

  public String getAddressLine1() {
    return addressLine1;
  }

  public String getAddressLine2() {
    return addressLine2;
  }

  public String getCity() {
    return city;
  }

  public String getState() {
    return state;
  }

  public String getPostalCode() {
    return postalCode;
  }

  public String getCountry() {
    return country;
  }

  public String getAvatarUrl() {
    return avatarUrl;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public String getStatus() {
    return status;
  }

  public String getPersonType() {
    return personType;
  }

  public Long getPersonId() {
    return personId;
  }

  public Set<Role> getRoles() {
    return roles;
  }

  public void markLogin() {
    this.lastLoginAt = Instant.now();
    this.failedLoginCount = 0;
    this.lockedUntil = null;
    this.updatedAt = Instant.now();
  }

  public boolean isActive() {
    return "ACTIVE".equals(status) && deletedAt == null;
  }

  public boolean isLocked() {
    return lockedUntil != null && lockedUntil.isAfter(Instant.now());
  }

  public void registerFailedLogin(int maxFailedLogins, long lockMinutes) {
    this.failedLoginCount++;
    if (this.failedLoginCount >= maxFailedLogins) {
      this.lockedUntil = Instant.now().plusSeconds(Math.max(1, lockMinutes) * 60);
    }
    this.updatedAt = Instant.now();
  }

  public int getFailedLoginCount() {
    return failedLoginCount;
  }

  public Instant getLockedUntil() {
    return lockedUntil;
  }

  public void updateEmail(String email) {
    this.email = email;
    this.updatedAt = Instant.now();
  }

  public void updateAvatarUrl(String avatarUrl) {
    this.avatarUrl = blankToNull(avatarUrl);
    this.updatedAt = Instant.now();
  }

  public void updateProfile(
      String firstName,
      String lastName,
      String email,
      String phone,
      String addressLine1,
      String addressLine2,
      String city,
      String state,
      String postalCode,
      String country) {
    this.firstName = blankToNull(firstName);
    this.lastName = blankToNull(lastName);
    this.email = email;
    this.phone = blankToNull(phone);
    this.addressLine1 = blankToNull(addressLine1);
    this.addressLine2 = blankToNull(addressLine2);
    this.city = blankToNull(city);
    this.state = blankToNull(state);
    this.postalCode = blankToNull(postalCode);
    this.country = blankToNull(country);
    this.updatedAt = Instant.now();
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  public void replaceRoles(Set<Role> roles) {
    this.roles = new HashSet<>(roles);
    this.updatedAt = Instant.now();
  }

  public void changePassword(String passwordHash) {
    this.passwordHash = passwordHash;
    this.updatedAt = Instant.now();
  }

  public void deactivate() {
    this.status = "INACTIVE";
    this.updatedAt = Instant.now();
  }

  public void activate() {
    this.status = "ACTIVE";
    this.deletedAt = null;
    this.updatedAt = Instant.now();
  }

  public Instant getLastLoginAt() {
    return lastLoginAt;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getDeletedAt() {
    return deletedAt;
  }
}
