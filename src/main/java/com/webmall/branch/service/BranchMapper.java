package com.webmall.branch.service;

import com.webmall.branch.api.BranchRequest;
import com.webmall.branch.api.BranchView;
import com.webmall.branch.api.OperatingHoursDto;
import com.webmall.branch.domain.Branch;
import com.webmall.branch.domain.OperatingHours;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class BranchMapper {

    private BranchMapper() {
    }

    static BranchView toView(Branch b) {
        List<OperatingHoursDto> hours = b.getOperatingHours().stream()
                .map(h -> new OperatingHoursDto(h.getDayOfWeek(), h.isClosed(), h.getOpensAt(), h.getClosesAt()))
                .toList();
        return new BranchView(b.getId(), b.getCode(), b.getName(), b.getType(), b.isDefaultBranch(), b.getStatus(),
                b.getEmail(), b.getPhone(), b.getAddressLine1(), b.getAddressLine2(), b.getCity(), b.getRegion(),
                b.getPostalCode(), b.getCountry(), b.getNotes(), hours, b.getCreatedAt(), b.getUpdatedAt(),
                b.getVersion());
    }

    /** Copies the editable fields (not code and default flag, which are fixed after creation). */
    static void applyDetails(Branch b, BranchRequest r) {
        b.setName(r.name().trim());
        b.setEmail(blank(r.email()));
        b.setPhone(blank(r.phone()));
        b.setAddressLine1(blank(r.addressLine1()));
        b.setAddressLine2(blank(r.addressLine2()));
        b.setCity(blank(r.city()));
        b.setRegion(blank(r.region()));
        b.setPostalCode(blank(r.postalCode()));
        b.setCountry(blank(r.country()));
        b.setNotes(blank(r.notes()));
        if (r.operatingHours() != null) {
            List<OperatingHours> hours = new ArrayList<>();
            for (OperatingHoursDto d : r.operatingHours()) {
                hours.add(new OperatingHours(d.dayOfWeek(), d.closed(),
                        d.closed() ? null : d.opensAt(), d.closed() ? null : d.closesAt()));
            }
            hours.sort(Comparator.comparingInt(OperatingHours::getDayOfWeek));
            b.getOperatingHours().clear();
            b.getOperatingHours().addAll(hours);
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
