package com.webmall.location.service;

import com.webmall.location.api.LocationRequest;
import com.webmall.location.api.LocationView;
import com.webmall.location.api.OperatingHoursDto;
import com.webmall.location.domain.Location;
import com.webmall.location.domain.OperatingHours;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class LocationMapper {

    private LocationMapper() {
    }

    static LocationView toView(Location l) {
        List<OperatingHoursDto> hours = l.getOperatingHours().stream()
                .map(h -> new OperatingHoursDto(h.getDayOfWeek(), h.isClosed(), h.getOpensAt(), h.getClosesAt()))
                .toList();
        return new LocationView(l.getId(), l.getParentId(), l.getCode(), l.getName(), l.getType(),
                l.isDefaultLocation(), l.isActive(), l.getEmail(), l.getPhone(), l.getAddressLine1(),
                l.getAddressLine2(), l.getCity(), l.getRegion(), l.getPostalCode(), l.getCountry(),
                l.getNotes(), hours, l.getCreatedAt(), l.getUpdatedAt(), l.getVersion());
    }

    /** Copies the editable fields (not type/parent/code, which have their own rules in the service). */
    static void applyDetails(Location l, LocationRequest r) {
        l.setName(r.name().trim());
        l.setEmail(blank(r.email()));
        l.setPhone(blank(r.phone()));
        l.setAddressLine1(blank(r.addressLine1()));
        l.setAddressLine2(blank(r.addressLine2()));
        l.setCity(blank(r.city()));
        l.setRegion(blank(r.region()));
        l.setPostalCode(blank(r.postalCode()));
        l.setCountry(blank(r.country()));
        l.setNotes(blank(r.notes()));
        if (r.operatingHours() != null) {
            List<OperatingHours> hours = new ArrayList<>();
            for (OperatingHoursDto d : r.operatingHours()) {
                hours.add(new OperatingHours(d.dayOfWeek(), d.closed(),
                        d.closed() ? null : d.opensAt(), d.closed() ? null : d.closesAt()));
            }
            hours.sort(Comparator.comparingInt(OperatingHours::getDayOfWeek));
            l.getOperatingHours().clear();
            l.getOperatingHours().addAll(hours);
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
