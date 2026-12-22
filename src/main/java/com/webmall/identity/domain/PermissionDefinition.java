package com.webmall.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * One row of the {@code permission} catalogue. The catalogue is data owned by the database migrations (each module
 * adds its permissions in its own migration), so the application only reads it. {@code code} equals the name of
 * the matching {@link com.webmall.shared.security.Permission} constant.
 */
@Entity
@Immutable
@Table(name = "permission")
@Getter
@NoArgsConstructor
public class PermissionDefinition {

    @Id
    private Long id;

    @Column(nullable = false, length = 60)
    private String code;

    @Column(nullable = false, length = 30)
    private String module;

    @Column(length = 300)
    private String description;
}
