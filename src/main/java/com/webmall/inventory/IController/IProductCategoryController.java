package com.webmall.inventory.IController;

import com.webmall.inventory.DTO.ProductCategoryDTO;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
@RequestMapping("/digimall/apiv1/productCategory")
public interface IProductCategoryController {



    @PostMapping
    public ResponseEntity<ProductCategoryDTO> createProductCategory(@RequestBody ProductCategoryDTO productCategoryDTO);
    @GetMapping("/all")
    public List<ProductCategoryDTO> getAllProductCategories();
    @GetMapping("/{id}")
    public  ProductCategoryDTO getProductCategoryById(@PathVariable(name="id") Long id);
    @PutMapping("/{id}")
    public  ResponseEntity<ProductCategoryDTO> updateProductCategory(@RequestBody ProductCategoryDTO productDTO, @PathVariable(name = "id") Long id);
    @DeleteMapping("/{id}")
    ResponseEntity<String> deleteProductCategory(@PathVariable (name="id") Long id);

}
