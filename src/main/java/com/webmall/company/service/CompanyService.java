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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;

import static com.webmall.company.service.CompanyMapper.applySettings;
import static com.webmall.company.service.CompanyMapper.blankToNull;
import static com.webmall.company.service.CompanyMapper.toView;

@Service
public class CompanyService implements CompanyLookup {

    private final JdbcTemplate db;
    private final CompanyRepository companies;
    private final AccessPolicy accessPolicy;
    private final ApplicationEventPublisher events;
    private final OwnerAccessProvider ownerAccess;

    public CompanyService(CompanyRepository companies, AccessPolicy accessPolicy,
                           ApplicationEventPublisher events, OwnerAccessProvider ownerAccess, JdbcTemplate db) {
        this.db = db;
        this.companies = companies;
        this.accessPolicy = accessPolicy;
        this.events = events;
        this.ownerAccess = ownerAccess;
    }

    /** Internal seed data has no Salesforce identity or activation credential. */
    @Transactional
    public CompanyRegistrationView register(RegisterCompanyRequest request) {
        return create(request, request.ownerEmail().trim().toLowerCase(Locale.ROOT), null, null);
    }

    @Transactional
    public CompanyRegistrationView provision(RegisterCompanyRequest request, String account, String contact, Long replace) {
        String email = request.ownerEmail().trim().toLowerCase(Locale.ROOT);
        return ownerAccess.existing(account, contact, email, replace)
                .orElseGet(() -> create(request, email, account, contact));
    }

    public CompanyRegistrationView invitationStatus(String account, String contact) {
        return ownerAccess.status(account, contact);
    }

    @Transactional
    public void revoke(String account, String contact, long version) {
        ownerAccess.revoke(account, contact, version);
    }

    // Serialize address allocation across PostgreSQL replicas until the company write commits.
    private void lockAddresses() {
        db.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            if ("PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())) {
                try (var statement = connection.createStatement()) {
                    statement.execute("select pg_advisory_xact_lock(hashtext('webmall.storefront_slug'))");
                }
            }
            return null;
        });
    }

    private CompanyRegistrationView create(RegisterCompanyRequest request, String ownerEmail, String account, String contact) {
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
        lockAddresses();
        company.setStorefrontSlug(StorefrontAddress.allocate(company.getDisplayName(), companies::existsByStorefrontSlug));
        Company saved = companies.save(company);

        events.publishEvent(new CompanyRegisteredEvent(saved.getId(), saved.getDisplayName(),
                saved.getMerchantType(), saved.getBusinessCategory(), saved.getCountry(), saved.getEmail(),
                saved.getPhone(), request.ownerFullName().trim(), ownerEmail));
        return ownerAccess.provision(saved.getId(), ownerEmail, account, contact);
    }

    @Transactional(readOnly = true)
    public CompanyView getCurrent() {
        CompanyContext context = accessPolicy.requirePermission(Permission.COMPANY_VIEW);
        return toView(load(context.companyId()));
    }

    /** Facts about a company for other modules; the caller is responsible for tenant checks. */
    @Override
    @Transactional(readOnly = true)
    public Long storefrontId(String slug) {
        return companies.storefrontId(slug).orElseThrow(() -> new BusinessRuleException("Store unavailable"));
    }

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
        if (slug == null) slug = company.getStorefrontSlug();
        if (!slug.equals(company.getStorefrontSlug())) {
            if (StorefrontAddress.reserved(slug)) {
                throw new BusinessRuleException("This storefront address is reserved. Choose another address.");
            }
            lockAddresses();
            if (companies.existsByStorefrontSlug(slug)) {
                throw new BusinessRuleException("The storefront address '" + slug + "' is already taken");
            }
        }
        applySettings(company, request, slug);
        if (request.bannerImage() != null) {
            db.update("delete from company_banner where company_id=?", company.getId());
            company.setBannerKey(null);
            if (!request.bannerImage().isEmpty()) {
                byte[] image = StorefrontBanner.decode(request.bannerImage());
                db.update("insert into company_banner(company_id, photo) values (?,?)", company.getId(), image);
                company.setBannerKey(java.util.UUID.randomUUID().toString());
            }
        }
        company.setProfileReviewed(true);
        return toView(companies.saveAndFlush(company));
    }

    @Transactional(readOnly = true)
    public CompanyRepository.SetupProgress setupProgress() {
        var context = accessPolicy.requireCompanyPermission(Permission.COMPANY_MANAGE);
        return companies.setupProgress(context.companyId());
    }

    @Transactional(readOnly = true)
    public String banner() {
        var ctx = accessPolicy.requirePermission(Permission.COMPANY_VIEW);
        return db.query("select photo from company_banner where company_id=?", (rs, i) ->
                java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)), ctx.companyId())
                .stream().findFirst().orElse("");
    }

    private Company load(Long id) {
        return companies.findById(id).orElseThrow(() -> new NotFoundException("Company", id));
    }
}
