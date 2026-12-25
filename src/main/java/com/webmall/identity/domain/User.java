package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * The one global identity of a person. A user can be a customer, own a company and work for several companies; what
 * they may do in each lives on {@code Customer}, {@link CompanyUser} and {@link UserBranch}. Local activation
 * stores only an encoded password and never modifies an external identity provider subject.
 * The table is {@code app_user} because "user" is a reserved word in PostgreSQL and H2.
 */
@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor
public class User extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "first_name", nullable = false, length = 75)
    private String firstName;
    @Column(name = "last_name", length = 75)
    private String lastName;
    @Column(nullable = false, length = 254)
    private String email;
    @Column(length = 40)
    private String phone;
    @Column(name = "identity_provider_id", length = 120)
    private String identityProviderId;

    @com.fasterxml.jackson.annotation.JsonIgnore
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    public String getFullName() {
        return lastName == null ? firstName : firstName + " " + lastName;
    }

    /** Splits at the first space: the onboarding API and the team form still send one full name. */
    public void setFullName(String fullName) {
        String trimmed = fullName.trim();
        int space = trimmed.indexOf(' ');
        firstName = space < 0 ? trimmed : trimmed.substring(0, space);
        lastName = space < 0 ? null : trimmed.substring(space + 1).trim();
    }
}
