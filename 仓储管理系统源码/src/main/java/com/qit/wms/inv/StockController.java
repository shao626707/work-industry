package com.qit.wms.inv;

import com.qit.wms.adm.LogOp;
import com.qit.wms.common.ApiResponse;
import com.qit.wms.common.BizException;
import com.qit.wms.common.IdempotentService;
import com.qit.wms.common.RequireRole;
import com.qit.wms.common.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** M-04 库存查询、流水、移位与调整接口。 */
@RestController
@RequestMapping("/api/v1")
public class StockController {

    private final StockService stockService;
    private final IdempotentService idempotent;

    public StockController(StockService stockService, IdempotentService idempotent) {
        this.stockService = stockService;
        this.idempotent = idempotent;
    }

    @GetMapping("/stocks")
    public ApiResponse<List<Map<String, Object>>> stocks(@RequestParam(required = false) String keyword,
                                                         @RequestParam(required = false) String zone,
                                                         @RequestParam(defaultValue = "false") boolean belowSafety) {
        return ApiResponse.ok(stockService.query(keyword, zone, belowSafety));
    }

    @GetMapping("/stock-transactions")
    public ApiResponse<List<Map<String, Object>>> transactions(@RequestParam(required = false) Long skuId,
                                                              @RequestParam(required = false) String type,
                                                              @RequestParam(required = false) String start,
                                                              @RequestParam(required = false) String end,
                                                              @RequestParam(defaultValue = "100") int limit) {
        return ApiResponse.ok(stockService.transactions(skuId, type, start, end, limit));
    }

    @PostMapping("/stocks/move")
    @LogOp("库内移位")
    public ApiResponse<Object> move(@RequestBody Map<String, Object> body) {
        String requestId = text(body.get("requestId"));
        return ApiResponse.ok(idempotent.execute(requestId, "/stocks/move", () -> stockService.move(
                num(body.get("stockId")), num(body.get("toLocationId")), numInt(body.get("qty")),
                UserContext.username())));
    }

    @PostMapping("/stocks/adjust")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("库存调整")
    public ApiResponse<Object> adjust(@RequestBody Map<String, Object> body) {
        String requestId = text(body.get("requestId"));
        String reason = text(body.get("reason"));
        return ApiResponse.ok(idempotent.execute(requestId, "/stocks/adjust", () -> stockService.adjust(
                num(body.get("stockId")), numInt(body.get("newQty")), reason, UserContext.username())));
    }

    private String text(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            throw BizException.param("缺少 requestId");
        }
        return String.valueOf(value);
    }

    private long num(Object value) {
        if (value == null) {
            throw BizException.param("参数缺失");
        }
        return ((Number) (value instanceof Number ? value : Long.parseLong(String.valueOf(value)))).longValue();
    }

    private int numInt(Object value) {
        return Math.toIntExact(num(value));
    }
}
