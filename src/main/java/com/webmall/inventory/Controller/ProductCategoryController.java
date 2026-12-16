package com.webmall.inventory.Controller;

import com.webmall.inventory.DTO.ProductCategoryDTO;
import com.webmall.inventory.IController.IProductCategoryController;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;


@RestController
public class ProductCategoryController implements IProductCategoryController {


    @Override
    public ResponseEntity<ProductCategoryDTO> createProductCategory(ProductCategoryDTO productCategoryDTO) {
        return null;
    }

    @Override
    public List<ProductCategoryDTO> getAllProductCategories() {
        return null ;
    }

    @Override
    public ProductCategoryDTO getProductCategoryById(Long id) {
        return null;
    }

    @Override
    public ResponseEntity<ProductCategoryDTO> updateProductCategory(ProductCategoryDTO productDTO, Long id) {
        return null;
    }

    @Override
    public ResponseEntity<String> deleteProductCategory(Long id) {
        return null;
    }
}
