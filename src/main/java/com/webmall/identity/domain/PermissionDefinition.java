package com.webmall.identity.domain;

import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * One system-defined capability (table {@code permission}). The catalogue is owned by the database migrations (each
 * module adds its permissions in its own migration), so the application only reads it. {@code developerName} equals
 * the name of the matching {@link com.webmall.shared.security.Permission} constant.
 */
@Entity
@Immutable
@Table(name = "permission")
@Getter
@NoArgsConstructor
public class PermissionDefinition {

    public enum Type { MERCHANT, CUSTOMER }

    @Id
    private Long id;

    @Column(name = "developer_name", nullable = false, length = 60)
    private String developerName;
    @Column(nullable = false, length = 120)
    private String label;
    @Column(length = 300)
    private String description;
    @Column(nullable = false, length = 30)
    private String module;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Type type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status;
}
