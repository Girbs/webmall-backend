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
import com.webmall.shared.media.MediaStorage;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;

import static com.webmall.company.service.CompanyMapper.applySettings;
import static com.webmall.company.service.CompanyMapper.blankToNull;


@Service
public class CompanyService implements CompanyLookup {

    private final JdbcTemplate db;
    private final MediaStorage storage;
    private final CompanyRepository companies;
    private final AccessPolicy accessPolicy;
    private final ApplicationEventPublisher events;
    private final OwnerAccessProvider ownerAccess;

    public CompanyService(CompanyRepository companies, AccessPolicy accessPolicy,
                           ApplicationEventPublisher events, OwnerAccessProvider ownerAccess, JdbcTemplate db, MediaStorage storage) {
        this.storage = storage;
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
    private CompanyView toView(Company company) {
        return CompanyMapper.toView(company, db.queryForList("""
                select upper(k.name) from company_category cc join product_category k on k.id=cc.category_id
                where cc.company_id=? and not cc.is_primary order by k.name
                """, String.class, company.getId()));
    }

    @Transactional
    public void govern(long id,boolean verified,java.util.Set<com.webmall.company.domain.BusinessCategory> categories) {
        db.update("update company set verified=?,version=version+1 where id=?",verified,id);
        classify(load(id),categories);
    }

    private void classify(Company company, java.util.Set<com.webmall.company.domain.BusinessCategory> secondary) {
        db.update("delete from company_category where company_id=?", company.getId());
        var categories = new java.util.HashSet<>(secondary);
        categories.add(company.getBusinessCategory());
        for (var category : categories) {
            boolean primary = category == company.getBusinessCategory();
            if (db.update("""
                    insert into company_category(company_id,category_id,is_primary,primary_slot)
                    select ?,id,?,? from product_category where category_type='BUSINESS' and slug=? and status='ACTIVE'
                    """, company.getId(), primary, primary ? 1 : null,
                    "business-" + category.name().toLowerCase(java.util.Locale.ROOT)) != 1)
                throw new BusinessRuleException("Business category unavailable");
        }
    }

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
        Company saved = companies.saveAndFlush(company);
        classify(saved, java.util.Set.of());
        db.update("""
                insert into company_license(company_id,license_id,status)
                select ?,id,'ACTIVE' from license where code='PRESENCE'
                or (code='SERVICES' and ?) or (? and code in ('COMMERCE','INVENTORY','POS','FINANCE','DELIVERY','ANALYTICS'))
                """, saved.getId(), request.offersServices(), account == null || request.sellsOnline() || request.sellsInStore());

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
    public boolean licensed(long companyId, String feature) {
        return Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from company_feature where company_id=? and code=?)",
                Boolean.class, companyId, feature));
    }

    @Override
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
        db.queryForObject("select id from company where id=? for update", Long.class, company.getId());
        var secondary = request.secondaryCategories() == null ? toView(company).secondaryCategories().stream()
                .map(com.webmall.company.domain.BusinessCategory::valueOf).collect(java.util.stream.Collectors.toSet())
                : request.secondaryCategories();
        applySettings(company, request, slug);
        classify(company, secondary);
        company.setBannerKey(replace(company.getId(), company.getBannerKey(), request.bannerImage(), false));
        company.setLogoKey(replace(company.getId(), company.getLogoKey(), request.logoImage(), true));
        if (request.logoImage() != null) company.setLogoUrl(null);
        company.setProfileReviewed(true);
        return toView(companies.saveAndFlush(company));
    }

    @Transactional(readOnly = true)
    public CompanyRepository.SetupProgress setupProgress() {
        var context = accessPolicy.requireCompanyPermission(Permission.COMPANY_MANAGE);
        return companies.setupProgress(context.companyId());
    }

    @Transactional(readOnly = true)
    public java.util.Map<String,String> banner() {
        var company = load(accessPolicy.requirePermission(Permission.COMPANY_VIEW).companyId());
        return java.util.Map.of("image", company.getBannerKey() == null ? "" : storage.url(company.getBannerKey()),
                "logo", company.getLogoKey() == null ? "" : storage.url(company.getLogoKey()));
    }

    private String replace(long company, String old, String data, boolean logo) {
        if (data == null) return old;
        if (!storage.enabled()) throw new BusinessRuleException("Company image storage is unavailable.");
        byte[] bytes = data.isEmpty() ? null : StorefrontBanner.decode(data, logo);
        String next = bytes == null ? null : StorefrontBanner.key(company, logo, java.util.UUID.randomUUID());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                String retired = status == STATUS_COMMITTED ? old : status == STATUS_ROLLED_BACK ? next : null;
                if (retired == null) return;
                try {
                    storage.remove(retired);
                } catch (RuntimeException failure) {
                    org.slf4j.LoggerFactory.getLogger(CompanyService.class).warn("Branding cleanup needed for {}", retired);
                }
            }
        });
        if (bytes != null) storage.put(next, bytes, logo ? "image/png" : "image/jpeg");
        return next;
    }

    private Company load(Long id) {
        return companies.findById(id).orElseThrow(() -> new NotFoundException("Company", id));
    }
}
