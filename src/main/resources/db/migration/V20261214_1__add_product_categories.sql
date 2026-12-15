CREATE TABLE product_category (
    id BIGINT NOT NULL AUTO_INCREMENT,
    organization_id BIGINT NOT NULL,
    category_group ENUM (
        'AGRICULTURE', 'LIVESTOCK', 'SEAFOOD',
        'DAIRY', 'PROCESSED_FOOD', 'UNCATEGORIZED'
    ) NOT NULL,
    name VARCHAR(255) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_product_category_organization_group_name
        UNIQUE (organization_id, category_group, name),
    CONSTRAINT fk_product_category_organization
        FOREIGN KEY (organization_id) REFERENCES organization_tb (id)
) ENGINE=InnoDB;

ALTER TABLE product
    ADD COLUMN category_group ENUM (
        'AGRICULTURE', 'LIVESTOCK', 'SEAFOOD',
        'DAIRY', 'PROCESSED_FOOD', 'UNCATEGORIZED'
    ) NULL,
    ADD COLUMN product_category_id BIGINT NULL;

UPDATE product
SET category_group = 'UNCATEGORIZED'
WHERE category_group IS NULL;

ALTER TABLE product
    MODIFY COLUMN category_group ENUM (
        'AGRICULTURE', 'LIVESTOCK', 'SEAFOOD',
        'DAIRY', 'PROCESSED_FOOD', 'UNCATEGORIZED'
    ) NOT NULL,
    ADD CONSTRAINT fk_product_product_category
        FOREIGN KEY (product_category_id) REFERENCES product_category (id);