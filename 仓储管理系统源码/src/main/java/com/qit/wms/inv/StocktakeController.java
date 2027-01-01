package com.qit.wms.inv;

import com.qit.wms.adm.LogOp;
import com.qit.wms.common.ApiResponse;
import com.qit.wms.common.BizException;
import com.qit.wms.common.IdempotentService;
import com.qit.wms.common.RequireRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** M-04 盘点接口。 */
@RestController
@RequestMapping("/api/v1/stocktakes")
public class StocktakeController {

    private final StocktakeService service;
    private final IdempotentService idempotent;

    public StocktakeController(StocktakeService service, IdempotentService idempotent) {
        this.service = service;
        this.idempotent = idempotent;
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @PostMapping
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("创建盘点单")
    public ApiResponse<Object> create(@RequestBody(required = false) Map<String, Object> body) {
        Long zoneId = body == null || body.get("zoneId") == null
                ? null : ((Number) body.get("zoneId")).longValue();
        return ApiResponse.ok(service.create(zoneId));
    }

    @PostMapping("/{id}/records")
    @LogOp("盘点录入")
    public ApiResponse<Object> record(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(service.record(id, body));
    }

    @PostMapping("/{id}/confirm")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("盘点差异确认")
    public ApiResponse<Object> confirm(@PathVariable long id, @RequestBody Map<String, Object> body) {
        Object requestId = body.get("requestId");
        if (requestId == null || String.valueOf(requestId).isBlank()) {
            throw BizException.param("缺少 requestId");
        }
        return ApiResponse.ok(idempotent.execute(String.valueOf(requestId), "/stocktakes/" + id + "/confirm",
                () -> service.confirm(id)));
    }
}
