package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A person. No password: real authentication is a later sprint, and the future identity provider will map its
 * subject to this record by email. What the person may do, and in which company, lives on {@link CompanyUser}.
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

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;
}
