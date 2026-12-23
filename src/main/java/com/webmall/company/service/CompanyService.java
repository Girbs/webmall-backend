package com.webmall.company.service;

import com.webmall.company.api.CompanyLookup;
import com.webmall.company.api.CompanyRegisteredEvent;
import com.webmall.company.api.CompanyRegistrationView;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.OwnerAccessProvider;
import com.webmall.company.api.RegisterCompanyRequest;
import com.webmall.company.api.UpdateCompanyRequest;
import com.webmall.company.domain.Company;
import com.webmall.company.repository.CompanyRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

import static com.webmall.company.service.CompanyMapper.applySettings;
import static com.webmall.company.service.CompanyMapper.blankToNull;
import static com.webmall.company.service.CompanyMapper.toView;

@Service
public class CompanyService implements CompanyLookup {

    private final CompanyRepository companies;
    private final AccessPolicy accessPolicy;
    private final ApplicationEventPublisher events;
    private final OwnerAccessProvider ownerAccess;

    public CompanyService(CompanyRepository companies, AccessPolicy accessPolicy,
                           ApplicationEventPublisher events, OwnerAccessProvider ownerAccess) {
        this.companies = companies;
        this.accessPolicy = accessPolicy;
        this.events = events;
        this.ownerAccess = ownerAccess;
    }

    /**
     * Onboarding. Saves the company and publishes {@link CompanyRegisteredEvent}; the default branch and the
     * owner user are created by listeners inside this same transaction (all-or-nothing). The owner's permanent
     * access link is issued in the same transaction, so a successful answer always carries a persisted link.
     *
     * Idempotent: when the same company (same company email and legal name) is registered again for an owner that
     * already exists, nothing is created and the existing company, owner and access link are returned. Any other
     * request for an already registered owner email is still rejected (HTTP 409).
     */
    @Transactional
    public CompanyRegistrationView register(RegisterCompanyRequest request) {
        String ownerEmail = request.ownerEmail().trim().toLowerCase();
        Optional<CompanyRegistrationView> existing = ownerAccess.findActiveOwnerByEmail(ownerEmail)
                .flatMap(owner -> companies.findById(owner.companyId()).filter(m -> sameCompany(m, request))
                        .map(m -> registrationOf(m, owner.userId(), false)));
        if (existing.isPresent()) {
            return existing.get();
        }
        return register(request, ownerEmail);
    }

    private CompanyRegistrationView register(RegisterCompanyRequest request, String ownerEmail) {
        Company company = new Company();
        company.setLegalName(request.legalName().trim());
        company.setDisplayName(request.displayName().trim());
        company.setMerchantType(request.merchantType());
        company.setBusinessCategory(request.businessCategory());
        company.setRegistrationNumber(blankToNull(request.registrationNumber()));
        company.setTaxId(blankToNull(request.taxId()));
        company.setEmail(request.email().trim().toLowerCase());
        company.setPhone(blankToNull(request.phone()));
        company.setCountry(request.country());
        company.setCurrency(request.currency());
        company.setTimezone(request.timezone());
        company.setDefaultTaxRate(BigDecimal.ZERO);
        company.setSellsOnline(request.sellsOnline());
        company.setSellsInStore(request.sellsInStore());
        company.setOffersServices(request.offersServices());
        Company saved = companies.save(company);

        events.publishEvent(new CompanyRegisteredEvent(saved.getId(), saved.getDisplayName(),
                saved.getMerchantType(), saved.getBusinessCategory(), saved.getCountry(), saved.getEmail(),
                saved.getPhone(), request.ownerFullName().trim(), ownerEmail));
        OwnerAccessProvider.OwnerRef owner = ownerAccess.findActiveOwnerByEmail(ownerEmail)
                .orElseThrow(() -> new IllegalStateException("The owner user was not created"));
        return registrationOf(saved, owner.userId(), true);
    }

    private CompanyRegistrationView registrationOf(Company company, Long ownerUserId, boolean created) {
        OwnerAccessProvider.OwnerAccess access = ownerAccess.accessFor(ownerUserId, company.getId());
        return new CompanyRegistrationView(true, created, toView(company), company.getId(), access.userId(),
                access.accessUrl());
    }

    private static boolean sameCompany(Company company, RegisterCompanyRequest request) {
        return company.getEmail().equalsIgnoreCase(request.email().trim())
                && company.getLegalName().equalsIgnoreCase(request.legalName().trim());
    }

    @Transactional(readOnly = true)
    public CompanyView getCurrent() {
        CompanyContext context = accessPolicy.requirePermission(Permission.COMPANY_VIEW);
        return toView(load(context.companyId()));
    }

    /** Facts about a company for other modules; the caller is responsible for tenant checks. */
    @Override
    @Transactional(readOnly = true)
    public CompanyView getView(Long companyId) {
        return toView(load(companyId));
    }

    @Transactional
    public CompanyView updateCurrent(UpdateCompanyRequest request) {
        CompanyContext context = accessPolicy.requireCompanyPermission(Permission.COMPANY_MANAGE);
        Company company = load(context.companyId());
        if (!request.version().equals(company.getVersion())) {
            throw new BusinessRuleException("The business profile was changed by someone else. Reload and retry.");
        }
        String slug = blankToNull(request.storefrontSlug());
        if (slug != null && companies.existsByStorefrontSlugAndIdNot(slug, company.getId())) {
            throw new BusinessRuleException("The storefront address '" + slug + "' is already taken");
        }
        if (request.storefrontPublished() && slug == null) {
            throw new BusinessRuleException("Set a storefront address before publishing the storefront");
        }
        applySettings(company, request, slug);
        return toView(companies.saveAndFlush(company));
    }

    private Company load(Long id) {
        return companies.findById(id).orElseThrow(() -> new NotFoundException("Company", id));
    }
}
