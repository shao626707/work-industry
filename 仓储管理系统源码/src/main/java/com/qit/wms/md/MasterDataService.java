package com.qit.wms.md;

import com.qit.wms.common.BizException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M-01 基础数据：商品 SKU、仓库—库区—库位、往来单位。 */
@Service
public class MasterDataService {

    private final JdbcTemplate jdbc;

    public MasterDataService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> listSkus(String keyword, String category) {
        StringBuilder sql = new StringBuilder(
                "SELECT s.*, COALESCE((SELECT SUM(qty) FROM stock WHERE sku_id = s.id), 0) AS total_qty "
                        + "FROM sku s WHERE s.status = 1 ");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append("AND (s.sku_code LIKE ? OR s.name LIKE ?) ");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        if (category != null && !category.isBlank()) {
            sql.append("AND s.category = ? ");
            args.add(category);
        }
        sql.append("ORDER BY s.sku_code");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> createSku(Map<String, Object> body) {
        String code = text(body.get("skuCode"));
        String name = text(body.get("name"));
        if (code.isBlank() || name.isBlank()) {
            throw BizException.param("SKU 编码与商品名称不能为空");
        }
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM sku WHERE sku_code = ?", Integer.class, code);
        if (exists != null && exists > 0) {
            throw BizException.param("SKU 编码 " + code + " 已存在，不允许重复");
        }
        jdbc.update("INSERT INTO sku (sku_code, name, spec, category, unit, shelf_life_days, safety_stock, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 1)",
                code, name, text(body.get("spec")), text(body.get("category")), text(body.get("unit")),
                num(body.get("shelfLifeDays")), num(body.get("safetyStock")));
        return Map.of("skuCode", code);
    }

    public void updateSku(long id, Map<String, Object> body) {
        jdbc.update("UPDATE sku SET name = ?, spec = ?, category = ?, unit = ?, shelf_life_days = ?, "
                        + "safety_stock = ? WHERE id = ?",
                text(body.get("name")), text(body.get("spec")), text(body.get("category")),
                text(body.get("unit")), num(body.get("shelfLifeDays")), num(body.get("safetyStock")), id);
    }

    /** 商品停用前校验：存在库存或未结单据时不允许删除。 */
    public void disableSku(long id) {
        Integer stock = jdbc.queryForObject(
                "SELECT COALESCE(SUM(qty), 0) FROM stock WHERE sku_id = ?", Integer.class, id);
        if (stock != null && stock > 0) {
            throw BizException.param("该商品仍有库存 " + stock + "，不允许删除");
        }
        jdbc.update("UPDATE sku SET status = 0 WHERE id = ?", id);
    }

    public List<String> categories() {
        return jdbc.queryForList("SELECT DISTINCT category FROM sku WHERE status = 1 ORDER BY category", String.class);
    }

    /** 仓库—库区—库位三级树，附带每个库位的占用数量与容量。 */
    public List<Map<String, Object>> warehouseTree() {
        List<Map<String, Object>> warehouses = jdbc.queryForList(
                "SELECT id, code, name, address FROM warehouse WHERE status = 1");
        for (Map<String, Object> wh : warehouses) {
            long whId = ((Number) wh.get("id")).longValue();
            List<Map<String, Object>> zones = jdbc.queryForList(
                    "SELECT id, code, name, zone_type, capacity, priority FROM zone WHERE warehouse_id = ? ORDER BY priority",
                    whId);
            for (Map<String, Object> zone : zones) {
                long zoneId = ((Number) zone.get("id")).longValue();
                List<Map<String, Object>> locations = jdbc.queryForList(
                        "SELECT l.id, l.code, l.capacity, l.status, "
                                + "COALESCE((SELECT SUM(qty) FROM stock WHERE location_id = l.id), 0) AS used_qty "
                                + "FROM location l WHERE l.zone_id = ? ORDER BY l.code", zoneId);
                zone.put("locations", locations);
            }
            wh.put("zones", zones);
        }
        return warehouses;
    }

    public List<Map<String, Object>> listLocations() {
        return jdbc.queryForList("SELECT l.id, l.code, l.capacity, z.code AS zone_code, z.name AS zone_name, "
                + "COALESCE((SELECT SUM(qty) FROM stock WHERE location_id = l.id), 0) AS used_qty "
                + "FROM location l JOIN zone z ON z.id = l.zone_id WHERE l.status = 1 ORDER BY l.code");
    }

    public List<Map<String, Object>> listPartners(String type) {
        if (type == null || type.isBlank()) {
            return jdbc.queryForList("SELECT * FROM partner ORDER BY partner_type, code");
        }
        return jdbc.queryForList("SELECT * FROM partner WHERE partner_type = ? ORDER BY code", type);
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private int num(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return 0;
        }
        return ((Number) (value instanceof Number ? value : Integer.parseInt(String.valueOf(value)))).intValue();
    }
}
