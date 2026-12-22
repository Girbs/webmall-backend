package com.webmall.inventory.Controller;

import com.webmall.inventory.DTO.ProductDTO;
import com.webmall.inventory.Model.Product;
import com.webmall.inventory.Repository.ProductRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Only create and list are implemented; the other endpoints answer an empty 200 and are kept for API compatibility. */
@RestController
@RequestMapping("/digimall/apiv1/product")
public class ProductController {

    private final ProductRepository products;

    public ProductController(ProductRepository products) {
        this.products = products;
    }

    @GetMapping("/api/my-endpoint")
    public String myEndpoint() {
        return "Hello, World!";
    }

    @PostMapping
    public ResponseEntity<Product> createProduct(@RequestBody Product product) {
        return ResponseEntity.ok(products.save(product));
    }

    @GetMapping
    public List<Product> getAllProduct() {
        return products.findAll();
    }

    @GetMapping("/{id}")
    public ProductDTO getProductById(@PathVariable Long id) {
        return null;
    }

    @PutMapping("/{id}")
    public ResponseEntity<ProductDTO> updateProduct(@RequestBody ProductDTO productDTO, @PathVariable Long id) {
        return null;
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<String> deleteProduct(@PathVariable Long id) {
        return null;
    }
}
