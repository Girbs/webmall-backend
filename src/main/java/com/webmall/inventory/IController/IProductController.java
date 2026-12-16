package com.webmall.inventory.IController;

import com.webmall.inventory.DTO.ProductDTO;
import com.webmall.inventory.Model.Product;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Optional;


@RequestMapping("/digimall/apiv1/product")
public interface IProductController {

    @GetMapping("/api/my-endpoint")
    public String myEndpoint();

    @PostMapping
    public ResponseEntity<Product> createproduct(@RequestBody Product product);
    @GetMapping
    public List<Product> getAllProduct();
    @GetMapping("/{id}")
    public  ProductDTO getProductById(@PathVariable (name="id") Long id);
    @PutMapping ("/{id}")
    public  ResponseEntity<ProductDTO> updateProduct(@RequestBody ProductDTO productDTO, @PathVariable(name = "id") Long id);
    @DeleteMapping("/{id}")
    ResponseEntity<String> deleteProduct(@PathVariable (name="id") Long id);

}
