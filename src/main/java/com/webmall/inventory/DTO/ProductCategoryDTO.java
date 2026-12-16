package com.webmall.inventory.DTO;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Set;

@Setter
@Getter
public class ProductCategoryDTO {
    private Long idCategory;
    private String categoryName;
    private String description;
    private List<ProductDTO> products;
}
