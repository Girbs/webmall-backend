package com.webmall.inventory.Controller;

import com.webmall.inventory.DTO.ProductCategoryDTO;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Placeholder endpoints: every one answers an empty 200 and is kept for API compatibility. */
@RestController
@RequestMapping("/digimall/apiv1/productCategory")
public class ProductCategoryController {

    @PostMapping
    public ResponseEntity<ProductCategoryDTO> createProductCategory(@RequestBody ProductCategoryDTO productCategoryDTO) {
        return null;
    }

    @GetMapping("/all")
    public List<ProductCategoryDTO> getAllProductCategories() {
        return null;
    }

    @GetMapping("/{id}")
    public ProductCategoryDTO getProductCategoryById(@PathVariable Long id) {
        return null;
    }

    @PutMapping("/{id}")
    public ResponseEntity<ProductCategoryDTO> updateProductCategory(@RequestBody ProductCategoryDTO productCategoryDTO,
                                                                    @PathVariable Long id) {
        return null;
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<String> deleteProductCategory(@PathVariable Long id) {
        return null;
    }
}
