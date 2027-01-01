package com.qit.wms.inb;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 上架库位推荐策略（M-02）。
 *
 * <p>打分规则：同品类归集优先 → 库位剩余容量足够 → 库区优先级高 → 占用率低。
 * 总分 = 库区优先级 × 1 + 占用率 × 50 − 同品类加成 30，分值越小越优先。</p>
 */
@Component
public class PutawayStrategy {

    private final JdbcTemplate jdbc;

    public PutawayStrategy(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> suggest(long skuId, int qty) {
        String category = jdbc.queryForObject("SELECT category FROM sku WHERE id = ?", String.class, skuId);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT l.id, l.code, l.capacity, z.code AS zone_code, z.priority, "
                        + "COALESCE(SUM(st.qty), 0) AS used, "
                        + "MAX(CASE WHEN sku.category = ? THEN 1 ELSE 0 END) AS same_category "
                        + "FROM location l JOIN zone z ON z.id = l.zone_id "
                        + "LEFT JOIN stock st ON st.location_id = l.id AND st.qty > 0 "
                        + "LEFT JOIN sku ON sku.id = st.sku_id "
                        + "WHERE l.status = 1 AND z.zone_type <> 'TEMP' "
                        + "GROUP BY l.id, l.code, l.capacity, z.code, z.priority "
                        + "ORDER BY l.code", category);

        Map<String, Object> best = null;
        double bestScore = Double.MAX_VALUE;
        Map<String, Object> fallback = null;
        int maxRemain = -1;
        for (Map<String, Object> row : rows) {
            int capacity = ((Number) row.get("capacity")).intValue();
            int used = ((Number) row.get("used")).intValue();
            int remain = capacity - used;
            double occupancy = capacity == 0 ? 1.0 : (double) used / capacity;
            boolean sameCategory = ((Number) row.get("same_category")).intValue() == 1;
            double score = ((Number) row.get("priority")).doubleValue() + occupancy * 50
                    - (sameCategory ? 30 : 0);
            if (remain >= qty && score < bestScore) {
                bestScore = score;
                best = row;
            }
            if (remain > maxRemain) {
                maxRemain = remain;
                fallback = row;
            }
        }
        Map<String, Object> chosen = best != null ? best : fallback;
        if (chosen == null) {
            throw new IllegalStateException("没有可用的上架库位，请先维护库位主数据");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("locationId", ((Number) chosen.get("id")).longValue());
        result.put("locationCode", chosen.get("code"));
        result.put("zoneCode", chosen.get("zone_code"));
        result.put("capacity", chosen.get("capacity"));
        result.put("usedQty", chosen.get("used"));
        result.put("sameCategory", ((Number) chosen.get("same_category")).intValue() == 1);
        result.put("enough", best != null);
        result.put("reason", best == null
                ? "所有库位剩余容量均不足，选择剩余容量最大的 " + chosen.get("code")
                : (Boolean.TRUE.equals(result.get("sameCategory"))
                        ? "同品类归集库位 " + chosen.get("code")
                        : "库区优先级与容量综合最优库位 " + chosen.get("code")));
        return result;
    }
}
