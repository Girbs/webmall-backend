package com.webmall.inventory.DTO;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Setter
@Getter
public class ProductCategoryDTO {
    private Long idCategory;
    private String categoryName;
    private String description;
    private List<ProductDTO> products;
}
