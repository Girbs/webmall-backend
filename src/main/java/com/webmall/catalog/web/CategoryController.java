package com.webmall.catalog.web;

import com.webmall.catalog.api.CategorySuggestionRequest;
import com.webmall.catalog.api.CategorySuggestionView;
import com.webmall.catalog.api.CategoryView;
import com.webmall.catalog.service.CategoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The global category tree (read-only for merchants) and their requests for missing categories. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/catalog")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping("/categories")
    public List<CategoryView> tree() {
        return service.tree();
    }

    @GetMapping("/category-requests")
    public List<CategorySuggestionView> requests() {
        return service.listRequests();
    }

    @PostMapping("/category-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public CategorySuggestionView request(@Valid @RequestBody CategorySuggestionRequest request) {
        return service.request(request);
    }
}
