package com.qit.wms.task;

import com.qit.wms.adm.LogOp;
import com.qit.wms.common.ApiResponse;
import com.qit.wms.common.BizException;
import com.qit.wms.common.IdempotentService;
import com.qit.wms.common.RequireRole;
import com.qit.wms.outb.OutboundService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** M-05 作业任务与终端：任务池、派工、拣货确认。 */
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final JdbcTemplate jdbc;
    private final OutboundService outboundService;
    private final IdempotentService idempotent;

    public TaskController(JdbcTemplate jdbc, OutboundService outboundService, IdempotentService idempotent) {
        this.jdbc = jdbc;
        this.outboundService = outboundService;
        this.idempotent = idempotent;
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String type) {
        StringBuilder sql = new StringBuilder(
                "SELECT t.id, t.task_no, t.task_type, t.source_order_no, t.qty, t.status, t.assignee, t.batch_no, "
                        + "t.created_at, t.finished_at, s.sku_code, s.name AS sku_name, "
                        + "fl.code AS from_location_code, tl.code AS to_location_code "
                        + "FROM task t JOIN sku s ON s.id = t.sku_id "
                        + "LEFT JOIN location fl ON fl.id = t.from_location_id "
                        + "LEFT JOIN location tl ON tl.id = t.to_location_id WHERE 1 = 1 ");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append("AND t.status = ? ");
            args.add(status);
        }
        if (type != null && !type.isBlank()) {
            sql.append("AND t.task_type = ? ");
            args.add(type);
        }
        sql.append("ORDER BY t.id DESC LIMIT 100");
        return ApiResponse.ok(jdbc.queryForList(sql.toString(), args.toArray()));
    }

    @PostMapping("/{id}/assign")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("任务派工")
    public ApiResponse<Void> assign(@PathVariable long id, @RequestBody Map<String, Object> body) {
        String assignee = String.valueOf(body.getOrDefault("assignee", "")).trim();
        if (assignee.isEmpty()) {
            throw BizException.param("请选择执行人");
        }
        int updated = jdbc.update("UPDATE task SET assignee = ?, status = 'ASSIGNED' WHERE id = ? "
                + "AND status IN ('PENDING','ASSIGNED')", assignee, id);
        if (updated == 0) {
            throw BizException.stateConflict("任务已结束，不能被派工");
        }
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/pick-confirm")
    @LogOp("拣货确认")
    public ApiResponse<Object> pickConfirm(@PathVariable long id, @RequestBody Map<String, Object> body) {
        Object requestId = body.get("requestId");
        if (requestId == null || String.valueOf(requestId).isBlank()) {
            throw BizException.param("缺少 requestId，写操作必须携带请求唯一标识");
        }
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        return ApiResponse.ok(idempotent.execute(String.valueOf(requestId), "/tasks/" + id + "/pick-confirm",
                () -> outboundService.pickConfirm(id, qty)));
    }
}
