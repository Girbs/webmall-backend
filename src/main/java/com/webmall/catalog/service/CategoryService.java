package com.webmall.catalog.service;

import com.webmall.catalog.api.CategorySuggestionRequest;
import com.webmall.catalog.api.CategorySuggestionView;
import com.webmall.catalog.api.CategoryView;
import com.webmall.catalog.domain.Category;
import com.webmall.catalog.domain.CategoryRequest;
import com.webmall.catalog.domain.SuggestionStatus;
import com.webmall.catalog.repository.CategoryRepository;
import com.webmall.catalog.repository.CategoryRequestRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Read access to the global category tree, and merchants' requests for categories that are missing from it. */
@Service
public class CategoryService {

    private final CategoryRepository categories;
    private final CategoryRequestRepository requests;
    private final AccessPolicy accessPolicy;

    public CategoryService(CategoryRepository categories, CategoryRequestRepository requests,
                           AccessPolicy accessPolicy) {
        this.categories = categories;
        this.requests = requests;
        this.accessPolicy = accessPolicy;
    }

    /** The whole tree, flat (parents before children); the portal assembles it. */
    @Transactional(readOnly = true)
    public List<CategoryView> tree() {
        accessPolicy.requirePermission(Permission.CATALOG_VIEW);
        List<Category> all = categories.findAllByOrderByParentIdAscSortOrderAscNameAsc();
        CategoryTree tree = new CategoryTree(all);
        return all.stream()
                .map(c -> new CategoryView(c.getId(), c.getParentId(), c.getName(), c.getSlug(), c.getSortOrder(),
                        c.isActive(), tree.isLeaf(c.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CategorySuggestionView> listRequests() {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATEGORY_REQUEST);
        return requests.findByMerchantIdOrderByCreatedAtDesc(ctx.merchantId()).stream()
                .map(r -> new CategorySuggestionView(r.getId(), r.getParentId(), r.getName(), r.getNote(),
                        r.getStatus(), r.getCreatedAt()))
                .toList();
    }

    @Transactional
    public CategorySuggestionView request(CategorySuggestionRequest body) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATEGORY_REQUEST);
        String name = body.name().trim();
        if (body.parentId() != null && !categories.existsById(body.parentId())) {
            throw new NotFoundException("Category", body.parentId());
        }
        if (requests.existsByMerchantIdAndNameIgnoreCaseAndStatus(ctx.merchantId(), name, SuggestionStatus.PENDING)) {
            throw new BusinessRuleException("You already asked for the category '" + name + "'");
        }
        CategoryRequest created = new CategoryRequest();
        created.setMerchantId(ctx.merchantId());
        created.setParentId(body.parentId());
        created.setName(name);
        created.setNote(body.note() == null || body.note().isBlank() ? null : body.note().trim());
        CategoryRequest saved = requests.save(created);
        return new CategorySuggestionView(saved.getId(), saved.getParentId(), saved.getName(), saved.getNote(),
                saved.getStatus(), saved.getCreatedAt());
    }
}
