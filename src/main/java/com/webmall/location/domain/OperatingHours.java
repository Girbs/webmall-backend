package com.webmall.location.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalTime;

/** Opening hours for one ISO day of week (1 = Monday ... 7 = Sunday). */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class OperatingHours {

    @Column(name = "day_of_week", nullable = false)
    private int dayOfWeek;

    @Column(name = "closed", nullable = false)
    private boolean closed;

    @Column(name = "opens_at")
    private LocalTime opensAt;

    @Column(name = "closes_at")
    private LocalTime closesAt;
}
