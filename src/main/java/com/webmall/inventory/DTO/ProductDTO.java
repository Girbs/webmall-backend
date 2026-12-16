package com.webmall.inventory.DTO;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;

@Data
public class ProductDTO {
    private Long idProduct;
    private String productName;
    private String photo;
  // private ProductCategoryDTO productCategory;
}
