package com.foodlogistics.outbound.allocation;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

// 가짜 재고와 같은 번호의 실제 LOT·재고 행. Allocation의 외래키가 가리킬 대상이다
class StockRows {
    // 자동 번호와 테스트가 정한 작은 번호의 충돌 방지
    private static final long AUTO_ID_START = 1_000_000;

    private final JdbcTemplate jdbc;

    StockRows(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        jdbc.execute("ALTER TABLE inventory_lot_tb ALTER COLUMN id RESTART WITH " + AUTO_ID_START);
        jdbc.execute("ALTER TABLE inventory_balance_tb ALTER COLUMN id RESTART WITH " + AUTO_ID_START);
    }

    void add(long balanceId, long lotId, long productId, LocalDate expirationDate, int available) {
        if (count("inventory_lot_tb", lotId) == 0) {
            jdbc.update("""
                    INSERT INTO inventory_lot_tb (id, product_id, lot_number, manufactured_date, expiration_date)
                    VALUES (?, ?, ?, ?, ?)""", lotId, productId, "FAKE-" + lotId, expirationDate.minusYears(1), expirationDate);
        }
        if (count("inventory_balance_tb", balanceId) == 0) {
            jdbc.update("""
                    INSERT INTO inventory_balance_tb (id, inventory_lot_id, storage_location_id,
                        available_quantity, allocated_quantity, quarantined_quantity, version)
                    VALUES (?, ?, ?, ?, 0, 0, 0)""", balanceId, lotId, addLocation(balanceId, productId), available);
        }
    }

    // 커밋하는 테스트의 뒷정리. 할당을 지운 뒤, 상품을 지우기 전에 부른다
    void removeOf(long organizationId) {
        jdbc.update("""
                DELETE FROM inventory_balance_tb WHERE inventory_lot_id IN (
                    SELECT l.id FROM inventory_lot_tb l JOIN product p ON p.id = l.product_id
                    WHERE p.organization_id = ?)""", organizationId);
        jdbc.update("DELETE FROM inventory_lot_tb WHERE product_id IN (SELECT id FROM product WHERE organization_id = ?)",
                organizationId);
        jdbc.update("DELETE FROM storage_location WHERE warehouse_id IN (SELECT id FROM warehouse WHERE organization_id = ?)",
                organizationId);
        jdbc.update("DELETE FROM warehouse WHERE organization_id = ?", organizationId);
    }

    // 재고마다 창고와 위치를 하나씩 만들어 같은 LOT의 위치 중복을 피한다
    private Long addLocation(long balanceId, long productId) {
        String code = "FAKE-" + balanceId;
        jdbc.update("""
                INSERT INTO warehouse (organization_id, code, name, status)
                SELECT organization_id, ?, '테스트 창고', 'ACTIVE' FROM product WHERE id = ?""", code, productId);
        jdbc.update("""
                INSERT INTO storage_location (warehouse_id, code, storage_type, capacity, used_capacity, status)
                SELECT MAX(id), ?, 'CHILLED', 1000000, 0, 'ACTIVE' FROM warehouse WHERE code = ?""", code, code);
        return jdbc.queryForObject("SELECT MAX(id) FROM storage_location WHERE code = ?", Long.class, code);
    }

    private int count(String table, long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ?", Integer.class, id);
    }
}
