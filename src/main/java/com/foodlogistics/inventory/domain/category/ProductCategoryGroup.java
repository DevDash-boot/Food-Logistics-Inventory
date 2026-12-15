package com.foodlogistics.inventory.domain.category;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ProductCategoryGroup {
    AGRICULTURE("농산물"),
    LIVESTOCK("축산물"),
    SEAFOOD("수산물"),
    DAIRY("유제품"),
    PROCESSED_FOOD("가공식품"),
    UNCATEGORIZED("미분류");

    private final String description;
}